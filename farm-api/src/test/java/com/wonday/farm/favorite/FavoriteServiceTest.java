package com.wonday.farm.favorite;
import static com.wonday.farm.application.testsupport.ApplicationTestData.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import com.wonday.farm.application.entity.ApplicationRequestLock;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.job.repository.*;
import com.wonday.farm.member.*;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.*;
import org.springframework.beans.BeanUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
// Repository mocks only. Does not prove MySQL locks, indexes or rollback.
class FavoriteServiceTest{
 final MemberRepository members=mock(MemberRepository.class);
 final FavoriteRepository favorites=mock(FavoriteRepository.class);
 final FavoriteReceiptRepository receipts=mock(FavoriteReceiptRepository.class);
 final ApplicationRequestLockRepository locks=mock(ApplicationRequestLockRepository.class);
 final JobPostingRepository postings=mock(JobPostingRepository.class);
 final WorkScheduleRepository schedules=mock(WorkScheduleRepository.class);
 final Map<String,FavoriteReceipt> saved=new HashMap<>();
 final Map<Long,Favorite> rows=new HashMap<>();
 final String addKey="12345678-1234-4123-8123-123456789abc",deleteKey="22345678-1234-4123-8123-123456789abc";
 final Instant now=Instant.parse("2026-12-03T01:02:03.123456789Z");
 FavoriteService service(Instant instant){return new FavoriteService(members,favorites,receipts,locks,postings,schedules,new AgriculturalCodeCatalog(),Clock.fixed(instant,ZoneOffset.UTC));}
 FavoriteService service(){return service(now);}
 @BeforeEach void setup(){
  when(members.findById(WORKER_ID)).thenReturn(Optional.of(member(WORKER_ID,MemberRole.WORKER)));
  when(locks.lockWorker(WORKER_ID)).thenReturn(Optional.of(BeanUtils.instantiateClass(ApplicationRequestLock.class)));
  when(postings.findByIdForUpdate(POSTING_ID)).thenReturn(Optional.of(posting(POSTING_ID,3)));
  when(favorites.findByWorkerIdAndPosting_Id(eq(WORKER_ID),anyLong())).thenAnswer(i->Optional.ofNullable(rows.get(i.getArgument(1))));
  when(favorites.saveAndFlush(any())).thenAnswer(i->{Favorite f=i.getArgument(0);if(f.getId()==null)ReflectionTestUtils.setField(f,"id",11L);rows.put(f.getPosting().getId(),f);return f;});
  when(receipts.findByWorkerIdAndRequestKey(eq(WORKER_ID),anyString())).thenAnswer(i->Optional.ofNullable(saved.get(i.getArgument(1))));
  when(receipts.saveAndFlush(any())).thenAnswer(i->{FavoriteReceipt r=i.getArgument(0);saved.put(r.getRequestKey(),r);return r;});
 }
 @Test void duplicateAddDoesNotMoveTimestampOrIncrementVersion(){
  var first=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var replay=service(now.plusSeconds(60)).change(WORKER_ID,POSTING_ID,true,0,addKey);
  assertThat(replay).isEqualTo(first);assertThat(first.favorite()).isTrue();assertThat(first.version()).isEqualTo(1);
  assertThat(first.favoritedAt()).isEqualTo(Instant.parse("2026-12-03T01:02:03.123456Z"));
  verify(favorites,times(1)).saveAndFlush(any());verify(receipts,times(1)).saveAndFlush(any());
 }
 @Test void replayOfAddAfterDeleteDoesNotReAdd(){
  var added=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var removed=service(now.plusSeconds(1)).change(WORKER_ID,POSTING_ID,false,1,deleteKey);
  assertThat(removed.favorite()).isFalse();assertThat(removed.version()).isEqualTo(2);
  assertThat(service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isEqualTo(added);
  assertThat(rows.get(POSTING_ID).isActive()).isFalse();assertThat(rows.get(POSTING_ID).getVersion()).isEqualTo(2);
 }
 @Test void deleteOfAbsentFavoriteIsStableWithoutCreatingRow(){
  var first=service().change(WORKER_ID,POSTING_ID,false,0,deleteKey);
  assertThat(first.favorite()).isFalse();assertThat(first.version()).isZero();
  assertThat(service().change(WORKER_ID,POSTING_ID,false,0,deleteKey)).isEqualTo(first);
  verify(favorites,never()).saveAndFlush(any());
 }
 @Test void noOpWithNewKeyKeepsVersionAndDate(){
  var first=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  assertThat(service(now.plusSeconds(2)).change(WORKER_ID,POSTING_ID,true,1,deleteKey)).isEqualTo(first);
 }
 @Test void reAddingMovesDateAndIncrementsVersion(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);service().change(WORKER_ID,POSTING_ID,false,1,deleteKey);
  var result=service(now.plusSeconds(60)).change(WORKER_ID,POSTING_ID,true,2,"32345678-1234-4123-8123-123456789abc");
  assertThat(result.favorite()).isTrue();assertThat(result.version()).isEqualTo(3);
  assertThat(result.favoritedAt()).isEqualTo(Instant.parse("2026-12-03T01:03:03.123456Z"));
 }
 @Test void staleVersionAndReusedKeyWithOtherBodyAreRejected(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,false,1,addKey)).isInstanceOfSatisfying(FavoriteException.class,e->assertThat(e.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT"));
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,false,0,deleteKey)).isInstanceOfSatisfying(FavoriteException.class,e->assertThat(e.code()).isEqualTo("FAVORITE_VERSION_CONFLICT"));
  assertThat(saved).hasSize(1);assertThat(rows.get(POSTING_ID).isActive()).isTrue();
 }
 @Test void otherRoleCannotReadOrWrite(){
  when(members.findById(WORKER_ID)).thenReturn(Optional.of(member(WORKER_ID,MemberRole.EMPLOYER)));
  assertThatThrownBy(()->service().count(WORKER_ID)).isInstanceOf(AccessDeniedException.class);
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isInstanceOf(AccessDeniedException.class);
  verifyNoInteractions(locks,favorites,receipts,postings,schedules);
 }
 @Test void closedPostingRemainsInFavoritesButHasNoRecruitingDates(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);var row=rows.get(POSTING_ID);
  var plan=schedule(row.getPosting(),201,LocalDate.parse("2026-12-10"),1);
  ReflectionTestUtils.setField(plan,"status",com.wonday.farm.job.entity.WorkSchedule.Status.CLOSED);
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(row));
  when(schedules.findForWorkerPostings(List.of(POSTING_ID))).thenReturn(List.of(plan));
  var result=service().page(WORKER_ID,20,null);
  assertThat(result.items()).hasSize(1);assertThat(result.items().getFirst().posting().recruitingWorkDates()).isEmpty();
  assertThat(result.items().getFirst().posting().workDates()).containsExactly(LocalDate.parse("2026-12-10"));
 }
 @Test void batchStatusIsScopedToWorkerAndDoesNotImportAnyBrowserState(){
  var posting=posting(POSTING_ID,3);when(postings.findAllById(List.of(POSTING_ID))).thenReturn(List.of(posting));
  when(favorites.findByWorkerIdAndPosting_IdIn(WORKER_ID,List.of(POSTING_ID))).thenReturn(List.of());
  var result=service().states(WORKER_ID,List.of(POSTING_ID,POSTING_ID));
  assertThat(result.items()).hasSize(1);assertThat(result.items().getFirst().favorite()).isFalse();assertThat(result.items().getFirst().version()).isZero();
  verify(favorites).findByWorkerIdAndPosting_IdIn(WORKER_ID,List.of(POSTING_ID));verifyNoInteractions(receipts,locks);
 }

 // ── 2026-12-03 단위 검증 보완(검증자). 위 기존 검사와 기대값은 바꾸지 않았다. ──
 static final String K3="32345678-1234-4123-8123-123456789abc",K4="42345678-1234-4123-8123-123456789abc";
 static final long OTHER_WORKER=6L;
 com.wonday.farm.job.entity.WorkSchedule plan(com.wonday.farm.job.entity.JobPosting posting,long id,String day,com.wonday.farm.job.entity.WorkSchedule.Status status){
  var plan=schedule(posting,id,LocalDate.parse(day),1);ReflectionTestUtils.setField(plan,"status",status);return plan;
 }
 Favorite row(long id,long postingId,String at){
  var f=new Favorite(WORKER_ID,posting(postingId,3),LocalDateTime.parse(at));ReflectionTestUtils.setField(f,"id",id);return f;
 }
 void otherWorker(){
  when(members.findById(OTHER_WORKER)).thenReturn(Optional.of(member(OTHER_WORKER,MemberRole.WORKER)));
  when(locks.lockWorker(OTHER_WORKER)).thenReturn(Optional.of(BeanUtils.instantiateClass(ApplicationRequestLock.class)));
 }
 String status(com.wonday.farm.job.entity.WorkSchedule...plans){
  var f=row(11,POSTING_ID,"2026-12-03T01:00:00");
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(f));
  when(schedules.findForWorkerPostings(List.of(POSTING_ID))).thenReturn(List.of(plans));
  return service().page(WORKER_ID,20,null).items().getFirst().posting().recruitmentStatus();
 }

 @Test void reverseOrder_replayOfDeleteAfterReAddDoesNotRemoveAgain(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var removed=service(now.plusSeconds(1)).change(WORKER_ID,POSTING_ID,false,1,deleteKey);
  service(now.plusSeconds(2)).change(WORKER_ID,POSTING_ID,true,2,K3);
  assertThat(service(now.plusSeconds(3)).change(WORKER_ID,POSTING_ID,false,1,deleteKey)).isEqualTo(removed);
  assertThat(rows.get(POSTING_ID).isActive()).isTrue();assertThat(rows.get(POSTING_ID).getVersion()).isEqualTo(3);
  verify(favorites,times(3)).saveAndFlush(any());assertThat(saved).hasSize(3);
 }
 @Test void noOpReceiptStaysStableAfterLaterChanges(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var noOp=service(now.plusSeconds(1)).change(WORKER_ID,POSTING_ID,true,1,K3);
  service(now.plusSeconds(2)).change(WORKER_ID,POSTING_ID,false,1,deleteKey);
  assertThat(service(now.plusSeconds(3)).change(WORKER_ID,POSTING_ID,true,1,K3)).isEqualTo(noOp);
  assertThat(noOp.version()).isEqualTo(1);assertThat(rows.get(POSTING_ID).isActive()).isFalse();
 }
 @Test void absentDeleteReceiptStaysVersionZeroAfterLaterAdd(){
  var absent=service().change(WORKER_ID,POSTING_ID,false,0,deleteKey);
  service(now.plusSeconds(1)).change(WORKER_ID,POSTING_ID,true,0,addKey);
  assertThat(service(now.plusSeconds(2)).change(WORKER_ID,POSTING_ID,false,0,deleteKey)).isEqualTo(absent);
  assertThat(absent.version()).isZero();assertThat(absent.favoritedAt()).isNull();assertThat(absent.updatedAt()).isNull();
  assertThat(rows.get(POSTING_ID).isActive()).isTrue();
 }
 @Test void deleteKeepsFavoritedAtAndMovesOnlyUpdatedAt(){
  var added=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var removed=service(now.plusSeconds(60)).change(WORKER_ID,POSTING_ID,false,1,deleteKey);
  assertThat(removed.favoritedAt()).isEqualTo(added.favoritedAt());
  assertThat(removed.updatedAt()).isEqualTo(Instant.parse("2026-12-03T01:03:03.123456Z"));
  var noOp=service(now.plusSeconds(120)).change(WORKER_ID,POSTING_ID,false,2,K3);
  assertThat(noOp).isEqualTo(removed);
 }
 @Test void receiptIsReturnedBeforeVersionCheckAndPostingLookup(){
  var added=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  when(postings.findByIdForUpdate(POSTING_ID)).thenReturn(Optional.empty());
  assertThat(service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isEqualTo(added);
  verify(postings,times(1)).findByIdForUpdate(anyLong());
 }
 @Test void lockOrderIsWorkerThenReceiptThenPostingThenRowThenReceiptSave(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var order=inOrder(locks,receipts,postings,favorites);
  order.verify(locks).ensureExists(WORKER_ID);order.verify(locks).lockWorker(WORKER_ID);
  order.verify(receipts).findByWorkerIdAndRequestKey(WORKER_ID,addKey);order.verify(postings).findByIdForUpdate(POSTING_ID);
  order.verify(favorites).findByWorkerIdAndPosting_Id(WORKER_ID,POSTING_ID);order.verify(favorites).saveAndFlush(any());order.verify(receipts).saveAndFlush(any());
 }
 @Test void writeIsOneReadCommittedTransactionAndReadsAreReadOnly()throws Exception{
  var write=FavoriteService.class.getMethod("change",long.class,long.class,boolean.class,long.class,String.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class);
  assertThat(write.isolation()).isEqualTo(org.springframework.transaction.annotation.Isolation.READ_COMMITTED);assertThat(write.readOnly()).isFalse();
  for(var m:List.of(FavoriteService.class.getMethod("count",long.class),FavoriteService.class.getMethod("states",long.class,List.class),FavoriteService.class.getMethod("page",long.class,int.class,String.class)))
   assertThat(m.getAnnotation(org.springframework.transaction.annotation.Transactional.class).readOnly()).as(m.getName()).isTrue();
 }
 @Test void missingLockRowOrPostingWritesNothing(){
  when(locks.lockWorker(WORKER_ID)).thenReturn(Optional.empty());
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isInstanceOf(IllegalStateException.class);
  when(locks.lockWorker(WORKER_ID)).thenReturn(Optional.of(BeanUtils.instantiateClass(ApplicationRequestLock.class)));
  assertThatThrownBy(()->service().change(WORKER_ID,999,true,0,addKey)).isInstanceOfSatisfying(FavoriteException.class,e->{
   assertThat(e.status().value()).isEqualTo(404);assertThat(e.code()).isEqualTo("JOB_POSTING_NOT_FOUND");});
  verify(favorites,never()).saveAndFlush(any());assertThat(saved).isEmpty();
 }
 @Test void sameKeyWithOtherPostingVersionOrActionIsRejected(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  for(Runnable r:List.<Runnable>of(()->service().change(WORKER_ID,102,true,0,addKey),()->service().change(WORKER_ID,POSTING_ID,true,1,addKey),()->service().change(WORKER_ID,POSTING_ID,false,0,addKey)))
   assertThatThrownBy(r::run).isInstanceOfSatisfying(FavoriteException.class,e->{assertThat(e.status().value()).isEqualTo(409);assertThat(e.code()).isEqualTo("IDEMPOTENCY_KEY_CONFLICT");});
  assertThat(rows.get(POSTING_ID).getVersion()).isEqualTo(1);verify(receipts,times(1)).saveAndFlush(any());
 }
 @Test void uppercaseKeyIsTheSameRequest(){
  var first=service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  assertThat(service().change(WORKER_ID,POSTING_ID,true,0,addKey.toUpperCase(Locale.ROOT))).isEqualTo(first);
  verify(receipts,times(1)).saveAndFlush(any());
 }
 @Test void invalidKeyPostingOrVersionIsRejectedBeforeAnyLookup(){
  for(String key:Arrays.asList(null,"","abc","12345678-1234-1123-8123-123456789abc","12345678-1234-4123-7123-123456789abc"," "+addKey,addKey+"\n"))
   assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,0,key)).as(String.valueOf(key)).isInstanceOfSatisfying(FavoriteException.class,e->assertThat(e.status().value()).isEqualTo(400));
  assertThatThrownBy(()->service().change(WORKER_ID,0,true,0,addKey)).isInstanceOf(FavoriteException.class);
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,-1,addKey)).isInstanceOf(FavoriteException.class);
  verifyNoInteractions(members,locks,favorites,receipts,postings,schedules);
 }
 @Test void damagedReceiptIsNotReportedAsSuccess(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  ReflectionTestUtils.setField(saved.get(addKey),"payload",saved.get(addKey).getPayload().replace("\"favorite\":true","\"favorite\":false"));
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isInstanceOf(IllegalStateException.class);
  assertThat(rows.get(POSTING_ID).getVersion()).isEqualTo(1);
 }
 @Test void versionLimitIsRejectedWithoutChangingRow(){
  service().change(WORKER_ID,POSTING_ID,true,0,addKey);ReflectionTestUtils.setField(rows.get(POSTING_ID),"version",Long.MAX_VALUE);
  assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,false,Long.MAX_VALUE,deleteKey)).isInstanceOfSatisfying(FavoriteException.class,e->assertThat(e.code()).isEqualTo("FAVORITE_VERSION_EXHAUSTED"));
  assertThat(rows.get(POSTING_ID).isActive()).isTrue();assertThat(saved).hasSize(1);
 }
 @Test void otherWorkersRowReceiptAndKeyAreNeverUsed(){
  otherWorker();service().change(WORKER_ID,POSTING_ID,true,0,addKey);
  var mine=service().change(OTHER_WORKER,POSTING_ID,false,0,addKey);
  assertThat(mine.favorite()).isFalse();assertThat(mine.version()).isZero();
  verify(locks).lockWorker(OTHER_WORKER);verify(receipts).findByWorkerIdAndRequestKey(OTHER_WORKER,addKey);verify(favorites).findByWorkerIdAndPosting_Id(OTHER_WORKER,POSTING_ID);
  assertThat(rows.get(POSTING_ID).isActive()).isTrue();assertThat(rows.get(POSTING_ID).getWorkerId()).isEqualTo(WORKER_ID);
 }
 @Test void nonWorkersCannotUseAnyFunction(){
  for(var who:Arrays.asList(Optional.of(member(WORKER_ID,MemberRole.EMPLOYER)),Optional.of(memberWithRoleCode(WORKER_ID,"UNKNOWN")),Optional.<Member>empty())){
   when(members.findById(WORKER_ID)).thenReturn(who);
   assertThatThrownBy(()->service().count(WORKER_ID)).isInstanceOf(AccessDeniedException.class);
   assertThatThrownBy(()->service().states(WORKER_ID,List.of(1L))).isInstanceOf(AccessDeniedException.class);
   assertThatThrownBy(()->service().page(WORKER_ID,20,null)).isInstanceOf(AccessDeniedException.class);
   assertThatThrownBy(()->service().change(WORKER_ID,POSTING_ID,true,0,addKey)).isInstanceOf(AccessDeniedException.class);
  }
  verifyNoInteractions(locks,favorites,receipts,postings,schedules);
 }
 @Test void countIsServerTotalOfActiveRowsForThisWorker(){
  when(favorites.countByWorkerIdAndActiveTrue(WORKER_ID)).thenReturn(123L);
  assertThat(service().count(WORKER_ID).totalCount()).isEqualTo(123);verify(favorites,only()).countByWorkerIdAndActiveTrue(WORKER_ID);
 }
 @Test void statesKeepRequestOrderAndDistinguishMissingPosting(){
  var active=row(11,101,"2026-12-03T01:00:00");
  when(postings.findAllById(List.of(102L,101L,999L))).thenReturn(List.of(posting(101,3),posting(102,3)));
  when(favorites.findByWorkerIdAndPosting_IdIn(WORKER_ID,List.of(102L,101L,999L))).thenReturn(List.of(active));
  var items=service().states(WORKER_ID,List.of(102L,101L,999L)).items();
  assertThat(items).extracting(FavoriteResponses.State::jobPostingId).containsExactly(102L,101L,999L);
  assertThat(items).extracting(FavoriteResponses.State::available).containsExactly(true,true,false);
  assertThat(items).extracting(FavoriteResponses.State::favorite).containsExactly(false,true,false);
 }
 @Test void statesRejectEmptyTooManyOrInvalidIds(){
  for(List<Long> ids:Arrays.asList(null,List.<Long>of(),List.of(0L),List.of(-1L),Arrays.asList(1L,null),java.util.stream.LongStream.rangeClosed(1,101).boxed().toList()))
   assertThatThrownBy(()->service().states(WORKER_ID,ids)).isInstanceOf(FavoriteException.class);
  assertThat(service().states(WORKER_ID,java.util.stream.LongStream.rangeClosed(1,100).boxed().toList()).items()).hasSize(100);
 }
 @Test void pageBoundaryReadsOneExtraRowAndCursorContinuesAfterLastVisible(){
  var a=row(13,103,"2026-12-03T03:00:00");var b=row(12,102,"2026-12-03T02:00:00.123456");var c=row(11,101,"2026-12-03T02:00:00.123456");
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(a,b,c));
  var first=service().page(WORKER_ID,2,null);
  assertThat(first.items()).extracting(i->i.state().jobPostingId()).containsExactly(103L,102L);assertThat(first.hasMore()).isTrue();
  var size=org.mockito.ArgumentCaptor.forClass(org.springframework.data.domain.Pageable.class);
  verify(favorites).page(eq(WORKER_ID),isNull(),isNull(),size.capture());
  assertThat(size.getValue().getPageSize()).isEqualTo(3);assertThat(size.getValue().getPageNumber()).isZero();
  when(favorites.page(eq(WORKER_ID),eq(LocalDateTime.parse("2026-12-03T02:00:00.123456")),eq(12L),any())).thenReturn(List.of(c));
  var second=service().page(WORKER_ID,2,first.nextCursor());
  assertThat(second.items()).extracting(i->i.state().jobPostingId()).containsExactly(101L);assertThat(second.hasMore()).isFalse();assertThat(second.nextCursor()).isNull();
 }
 @Test void exactLimitHasNoNextPageAndEmptyPageIsDistinct(){
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(row(11,101,"2026-12-03T01:00:00"),row(10,102,"2026-12-03T00:00:00")));
  var exact=service().page(WORKER_ID,2,null);assertThat(exact.items()).hasSize(2);assertThat(exact.hasMore()).isFalse();assertThat(exact.nextCursor()).isNull();
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of());
  assertThat(service().page(WORKER_ID,2,null)).isEqualTo(new FavoriteResponses.Page(List.of(),null,false));
 }
 @Test void wholeMinuteCursorRoundTrips(){
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(row(11,101,"2026-12-03T01:00:00"),row(10,102,"2026-12-03T00:00:00")));
  var cursor=service().page(WORKER_ID,1,null).nextCursor();service().page(WORKER_ID,1,cursor);
  verify(favorites).page(eq(WORKER_ID),eq(LocalDateTime.parse("2026-12-03T01:00:00")),eq(11L),any());
 }
 @Test void limitAndCursorAreValidated(){
  for(int limit:new int[]{0,-1,51})assertThatThrownBy(()->service().page(WORKER_ID,limit,null)).isInstanceOf(FavoriteException.class);
  var encode=(java.util.function.Function<String,String>)s->Base64.getUrlEncoder().withoutPadding().encodeToString(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
  for(String cursor:List.of("","!","a".repeat(201),encode.apply("5|x|1"),encode.apply("5|2026-12-03T01:00|0"),encode.apply("5|2026-12-03T01:00"),encode.apply("5|2026-12-03T01:00|1|2"),
    encode.apply(OTHER_WORKER+"|2026-12-03T01:00|1")))
   assertThatThrownBy(()->service().page(WORKER_ID,20,cursor)).as(cursor).isInstanceOfSatisfying(FavoriteException.class,e->assertThat(e.status().value()).isEqualTo(400));
  verifyNoInteractions(favorites,schedules);
  service().page(WORKER_ID,50,null);service().page(WORKER_ID,1,null);
 }
 @Test void recruitmentStatusDistinguishesRecruitingPausedEndedAndUnknown(){
  var p=posting(POSTING_ID,3);var S=com.wonday.farm.job.entity.WorkSchedule.Status.class;
  var OPEN=Enum.valueOf(S,"OPEN");var PAUSED=Enum.valueOf(S,"PAUSED");var CLOSED=Enum.valueOf(S,"CLOSED");var REMOVED=Enum.valueOf(S,"REMOVED");
  assertThat(status(plan(p,1,"2026-12-10",OPEN),plan(p,2,"2026-12-11",PAUSED))).isEqualTo("RECRUITING");
  assertThat(status(plan(p,1,"2026-12-10",PAUSED),plan(p,2,"2026-12-11",CLOSED))).isEqualTo("PAUSED");
  assertThat(status(plan(p,1,"2026-12-10",CLOSED),plan(p,2,"2026-12-11",REMOVED))).isEqualTo("ENDED");
  assertThat(status(plan(p,1,"2026-12-01",OPEN),plan(p,2,"2026-12-02",PAUSED))).isEqualTo("ENDED");
  assertThat(status()).isEqualTo("UNKNOWN");
  var legacy=posting(POSTING_ID,3);ReflectionTestUtils.setField(legacy,"timeZone",null);
  assertThat(status(plan(legacy,1,"2026-12-10",OPEN))).isEqualTo("UNKNOWN");
  assertThat(status(plan(legacy,1,"2026-12-10",PAUSED))).isEqualTo("UNKNOWN");
  assertThat(status(plan(legacy,1,"2026-12-10",CLOSED))).isEqualTo("ENDED");
  var noStart=plan(p,1,"2026-12-10",OPEN);ReflectionTestUtils.setField(noStart,"plannedStartAt",null);
  assertThat(status(noStart)).isEqualTo("UNKNOWN");
 }
 @Test void recruitingStopsExactlyAtStart(){
  // schedule: 2026-12-10 09:00 GMT+9 = 00:00Z
  var f=row(11,POSTING_ID,"2026-12-03T01:00:00");var p=plan(f.getPosting(),1,"2026-12-10",com.wonday.farm.job.entity.WorkSchedule.Status.OPEN);
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(f));when(schedules.findForWorkerPostings(List.of(POSTING_ID))).thenReturn(List.of(p));
  assertThat(service(Instant.parse("2026-12-09T23:59:59.999Z")).page(WORKER_ID,20,null).items().getFirst().posting().recruitmentStatus()).isEqualTo("RECRUITING");
  assertThat(service(Instant.parse("2026-12-10T00:00:00Z")).page(WORKER_ID,20,null).items().getFirst().posting().recruitmentStatus()).isEqualTo("ENDED");
 }
 @Test void pageDoesNotMixSchedulesOfOtherPostings(){
  var a=row(12,101,"2026-12-03T02:00:00");var b=row(11,102,"2026-12-03T01:00:00");
  when(favorites.page(eq(WORKER_ID),isNull(),isNull(),any())).thenReturn(List.of(a,b));
  when(schedules.findForWorkerPostings(List.of(101L,102L))).thenReturn(List.of(plan(b.getPosting(),2,"2026-12-11",com.wonday.farm.job.entity.WorkSchedule.Status.OPEN),
   plan(a.getPosting(),1,"2026-12-10",com.wonday.farm.job.entity.WorkSchedule.Status.CLOSED)));
  var items=service().page(WORKER_ID,20,null).items();
  assertThat(items).extracting(i->i.posting().recruitmentStatus()).containsExactly("ENDED","RECRUITING");
  assertThat(items).extracting(i->i.posting().workDates()).containsExactly(List.of(LocalDate.parse("2026-12-10")),List.of(LocalDate.parse("2026-12-11")));
 }
 @Test void listQueryIsScopedActiveAndOrderedByRecentFavorite()throws Exception{
  var q=FavoriteRepository.class.getMethod("page",long.class,LocalDateTime.class,Long.class,org.springframework.data.domain.Pageable.class).getAnnotation(org.springframework.data.jpa.repository.Query.class).value().replaceAll("\\s+"," ");
  assertThat(q).contains("f.workerId=:workerId").contains("f.active=true").contains("order by f.favoritedAt desc,f.id desc").contains("f.favoritedAt<:beforeAt").contains("f.id<:beforeId");
 }
}
