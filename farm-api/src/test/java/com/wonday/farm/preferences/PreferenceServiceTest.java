package com.wonday.farm.preferences;
import static com.wonday.farm.application.testsupport.ApplicationTestData.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.wonday.farm.member.*;
import jakarta.persistence.*;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;
// 검증자 작성(2026-12-04). 저장소는 모의 객체다. 실제 MySQL 잠금·트랜잭션·CHECK는 검증하지 않는다.
class PreferenceServiceTest{
 final MemberRepository members=mock(MemberRepository.class);
 final WorkerPreferencesRepository repo=mock(WorkerPreferencesRepository.class);
 final Instant now=Instant.parse("2026-12-04T01:02:03.123456789Z");
 WorkerPreferences row;
 PreferenceService service(){return new PreferenceService(members,repo,Clock.fixed(now,ZoneOffset.UTC));}
 static PreferenceService.Input in(int v,List<String> r,List<String> c,List<String> g){return new PreferenceService.Input(v,r,c,g);}
 static PreferenceService.Input in(int v,String... regions){return in(v,List.of(regions),List.of(),List.of());}
 @BeforeEach void setup(){
  row=null;var worker=member(WORKER_ID,MemberRole.WORKER);
  when(members.findById(WORKER_ID)).thenReturn(Optional.of(worker));when(members.findByIdForPreferencesUpdate(WORKER_ID)).thenReturn(Optional.of(worker));
  when(repo.findById(WORKER_ID)).thenAnswer(i->Optional.ofNullable(row));
  when(repo.saveAndFlush(any())).thenAnswer(i->row=i.getArgument(0));
 }
 void stored(int version,String... regions){row=new WorkerPreferences(WORKER_ID);row.replace(List.of(regions),List.of(),List.of(),LocalDateTime.of(2026,12,1,0,0));ReflectionTestUtils.setField(row,"version",version);}
 void rejects(int status,String code,Runnable run){
  assertThatThrownBy(run::run).isInstanceOfSatisfying(PreferenceException.class,e->{assertThat(e.code()).isEqualTo(code);assertThat(e.status().value()).isEqualTo(status);});
 }
 void unchanged(){verify(repo,never()).saveAndFlush(any());}

 @Test void unregisteredIsEmptyVersionZeroWithoutCreatingRow(){
  var v=service().get(WORKER_ID);assertThat(v).isEqualTo(new PreferenceService.View(false,List.of(),List.of(),List.of(),0,null));unchanged();
  verify(members,never()).findByIdForPreferencesUpdate(anyLong());
 }
 @Test void emptyConditionsCanBeSavedAndStayDistinctFromUnregistered(){
  var v=service().put(WORKER_ID,in(0));
  assertThat(v.registered()).isTrue();assertThat(v.version()).isEqualTo(1);assertThat(v.regions()).isEmpty();assertThat(v.cropCodes()).isEmpty();assertThat(v.workGroupIds()).isEmpty();
  assertThat(service().get(WORKER_ID)).isEqualTo(v);
 }
 @Test void firstSaveNormalizesRegionsRemovesDuplicatesSortsAndUsesUtcMicros(){
  var v=service().put(WORKER_ID,in(0,List.of("41500","41","11110","41","11110"),List.of("FT2","FT1","FT2"),List.of("OPEN_FIELD_HARVEST","FACILITY_HARVEST","OPEN_FIELD_HARVEST")));
  assertThat(v.regions()).containsExactly("11110","41");assertThat(v.cropCodes()).containsExactly("FT1","FT2");assertThat(v.workGroupIds()).containsExactly("FACILITY_HARVEST","OPEN_FIELD_HARVEST");
  assertThat(v.updatedAt()).isEqualTo(OffsetDateTime.parse("2026-12-04T01:02:03.123456Z"));assertThat(row.regions()).isEqualTo(v.regions());
 }
 @Test void changeIncrementsVersionOnceAndReplacesEveryCategory(){
  stored(3,"41");var v=service().put(WORKER_ID,in(3,List.of(),List.of("FT1"),List.of()));
  assertThat(v.version()).isEqualTo(4);assertThat(v.regions()).isEmpty();assertThat(v.cropCodes()).containsExactly("FT1");
 }
 @Test void sameContentReplayWithPreviousOrCurrentVersionReturnsStoredResult(){
  var first=service().put(WORKER_ID,in(0,"41"));
  for(int v:new int[]{0,1})assertThat(service().put(WORKER_ID,in(v,"41500","41"))).isEqualTo(first);
  verify(repo,times(1)).saveAndFlush(any());
 }
 @Test void replayIsLimitedToTheImmediatelyPreviousVersion(){
  stored(5,"41");
  assertThat(service().put(WORKER_ID,in(4,"41")).version()).isEqualTo(5);
  for(int v:new int[]{0,3,6})rejects(409,"PREFERENCES_VERSION_CONFLICT",()->service().put(WORKER_ID,in(v,"41")));unchanged();
 }
 @Test void differentContentWithStaleOrFutureVersionConflictsAndKeepsRow(){
  stored(5,"41");for(int v:new int[]{0,4,6})rejects(409,"PREFERENCES_VERSION_CONFLICT",()->service().put(WORKER_ID,in(v,"11")));
  assertThat(row.regions()).containsExactly("41");assertThat(row.version()).isEqualTo(5);unchanged();
 }
 @Test void unregisteredWithNonZeroVersionConflicts(){rejects(409,"PREFERENCES_VERSION_CONFLICT",()->service().put(WORKER_ID,in(1,"41")));unchanged();}
 @Test void exhaustedVersionIsRejectedButReplayStillReads(){
  stored(Integer.MAX_VALUE,"41");rejects(409,"PREFERENCES_VERSION_EXHAUSTED",()->service().put(WORKER_ID,in(Integer.MAX_VALUE,"11")));
  assertThat(service().put(WORKER_ID,in(Integer.MAX_VALUE,"41")).version()).isEqualTo(Integer.MAX_VALUE);unchanged();
 }
 @Test void invalidInputIsRejectedBeforeLockingMember(){
  var many=IntStream.range(0,101).mapToObj(i->"FT"+i).toList();
  var bad=new ArrayList<PreferenceService.Input>(List.of(in(-1),in(0,"99"),in(0,"4150"),in(0,"41' OR"),in(0,""),in(0,List.of(),List.of("a-b"),List.of()),in(0,List.of(),List.of("x".repeat(41)),List.of()),
   in(0,List.of(),many,List.of()),in(0,List.of(),List.of(),List.of("PRUNING")),in(0,List.of(),List.of(" "),List.of()),
   in(0,null,List.of(),List.of()),in(0,List.of(),null,List.of()),in(0,List.of(),List.of(),null),in(0,Collections.singletonList(null),List.of(),List.of())));
  bad.add(null);for(var i:bad)rejects(400,"INVALID_PREFERENCES",()->service().put(WORKER_ID,i));
  verifyNoInteractions(members);verifyNoInteractions(repo);
 }
 @Test void conditionsThatCannotFitTheSearchAddressAreRejected(){
  var longCodes=IntStream.range(0,100).mapToObj(i->String.format("%040d",i)).toList();
  rejects(400,"INVALID_PREFERENCES",()->service().put(WORKER_ID,in(0,List.of(),longCodes,List.of())));verifyNoInteractions(repo);
 }
 @Test void sixGroupsAndHundredCropsFitTheColumns(){
  var crops=IntStream.range(0,100).mapToObj(i->String.format("C%04d",i)).toList();
  var groups=List.of("OPEN_FIELD_HARVEST","OPEN_FIELD_TRANSPLANTING","OPEN_FIELD_PESTICIDE_SPRAYING","FACILITY_HARVEST","FACILITY_TRANSPLANTING","FACILITY_PESTICIDE_SPRAYING");
  var v=service().put(WORKER_ID,in(0,List.of("41"),crops,groups));
  assertThat(v.cropCodes()).hasSize(100);assertThat(v.workGroupIds()).hasSize(6);assertThat(String.join(",",groups).length()).isLessThanOrEqualTo(255);
 }
 @Test void writeLocksMemberBeforeReadingPreferences(){
  service().put(WORKER_ID,in(0,"41"));var order=inOrder(members,repo);
  order.verify(members).findByIdForPreferencesUpdate(WORKER_ID);order.verify(repo).findById(WORKER_ID);order.verify(repo).saveAndFlush(any());verify(members,never()).findById(anyLong());
 }
 @Test void employerMissingAndNonPositiveMembersAreDenied(){
  when(members.findById(8L)).thenReturn(Optional.of(member(8L,MemberRole.EMPLOYER)));when(members.findByIdForPreferencesUpdate(8L)).thenReturn(Optional.of(member(8L,MemberRole.EMPLOYER)));
  for(long id:new long[]{8,9,0,-1}){rejects(403,"WORKER_ROLE_REQUIRED",()->service().get(id));rejects(403,"WORKER_ROLE_REQUIRED",()->service().put(id,in(0)));}
  verifyNoInteractions(repo);
 }
 @Test void anotherMemberKeepsSeparateRow(){
  stored(2,"41");var other=member(77L,MemberRole.WORKER);when(members.findById(77L)).thenReturn(Optional.of(other));when(repo.findById(77L)).thenReturn(Optional.empty());
  assertThat(service().get(77L).registered()).isFalse();
 }
 @Test void saveFailurePropagatesForTheApiToReport(){
  doThrow(new org.springframework.dao.DataIntegrityViolationException("x")).when(repo).saveAndFlush(any());
  assertThatThrownBy(()->service().put(WORKER_ID,in(0,"41"))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
 }
 @Test void inputDoesNotPrintConditions(){assertThat(in(0,"41500").toString()).doesNotContain("41500");}
 // 선언 확인이다. 실제 잠금·트랜잭션 동작은 검증하지 않는다.
 @Test void lockTransactionAndColumnDeclarations()throws Exception{
  var lock=MemberRepository.class.getMethod("findByIdForPreferencesUpdate",long.class);
  assertThat(lock.getAnnotation(Lock.class).value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);assertThat(lock.getAnnotation(org.springframework.data.jpa.repository.Query.class).value()).contains("m.id = :memberId");
  assertThat(PreferenceService.class.getMethod("get",long.class).getAnnotation(Transactional.class).readOnly()).isTrue();
  assertThat(PreferenceService.class.getMethod("put",long.class,PreferenceService.Input.class).getAnnotation(Transactional.class).readOnly()).isFalse();
  assertThat(WorkerPreferences.class.getAnnotation(Table.class).name()).isEqualTo("worker_job_preferences");
  var columns=Arrays.stream(WorkerPreferences.class.getDeclaredFields()).filter(f->f.isAnnotationPresent(Column.class)).map(f->{var n=f.getAnnotation(Column.class).name();return n.isEmpty()?f.getName():n;}).collect(Collectors.toSet());
  assertThat(columns).containsExactlyInAnyOrder("member_id","region_codes","crop_codes","work_group_ids","version","updated_at_utc");
  assertThat(Arrays.stream(PreferenceService.View.class.getRecordComponents()).map(c->c.getName())).containsExactly("registered","regions","cropCodes","workGroupIds","version","updatedAt");
 }
 // V22 정적 확인(파일 읽기만). Flyway를 실행하지 않는다.
 @Test void migrationFileDeclaresTheEntityColumns()throws Exception{
  var sql=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/resources/db/migration/V22__add_worker_job_preferences.sql"));
  for(String c:List.of("member_id BIGINT NOT NULL PRIMARY KEY","region_codes TEXT NOT NULL","crop_codes TEXT NOT NULL","work_group_ids VARCHAR(255) NOT NULL","version INT NOT NULL","updated_at_utc DATETIME(6) NOT NULL","FOREIGN KEY (member_id) REFERENCES member(id)","CHECK (version >= 1)"))assertThat(sql).contains(c);
  assertThat(sql.toLowerCase()).doesNotContain("work_date").doesNotContain("start_time").doesNotContain("keyword").doesNotContain("insert ").doesNotContain("update ");
 }
}
