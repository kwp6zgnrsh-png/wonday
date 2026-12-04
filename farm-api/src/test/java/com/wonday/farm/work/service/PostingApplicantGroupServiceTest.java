package com.wonday.farm.work.service;
import static com.wonday.farm.application.testsupport.ApplicationTestData.member;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.wonday.farm.member.*;
import com.wonday.farm.work.exception.WorkApplicantException;
import com.wonday.farm.work.repository.*;
import com.wonday.farm.work.validation.WorkApplicantCursor;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.annotation.*;
// 검증자 작성(2026-12-04). 저장소는 모의 객체다. 실제 SQL 실행을 증명하지 않는다.
class PostingApplicantGroupServiceTest{
 static final long E=2002,P=1;
 final MemberRepository members=mock(MemberRepository.class);final WorkApplicantRepository owned=mock(WorkApplicantRepository.class);final PostingApplicantGroupRepository repo=mock(PostingApplicantGroupRepository.class);
 final PostingApplicantGroupService service=new PostingApplicantGroupService(members,owned,repo);
 record G(long getWorkerId,long getAnchorId) implements PostingApplicantGroupRepository.Group{}
 record R(long getWorkerId,String getName,String getMaskedPhone,String getPhoneState,long getApplicationId,long getWorkScheduleId,LocalDate getWorkDate,int getApplicationRound,String getStatus,String getNotSelectedReasonCode,String getWorkStatus) implements PostingApplicantGroupRepository.Row{}
 static R r(long w,long app,long schedule,String date,String status,String reason,String work){return new R(w,"가상 "+w,"010-****-0001","AVAILABLE",app,schedule,LocalDate.parse(date),1,status,reason,work);}
 static List<PostingApplicantGroupRepository.Group> groups(int n){return IntStream.rangeClosed(1,n).mapToObj(i->(PostingApplicantGroupRepository.Group)new G(500+i,100+i)).toList();}
 void rowsForAny(){when(repo.rows(anyLong(),anyLong(),anyList())).thenAnswer(i->((List<Long>)i.getArgument(2)).stream().map(w->(PostingApplicantGroupRepository.Row)r(w,w-400,11,"2026-12-20","PENDING",null,"PENDING")).toList());}
 @BeforeEach void setup(){when(members.findById(E)).thenReturn(Optional.of(member(E,MemberRole.EMPLOYER)));when(owned.findOwnedPosting(E,P)).thenReturn(Optional.of(P));}
 void rejects(String code,int status,Runnable run){assertThatThrownBy(run::run).isInstanceOfSatisfying(WorkApplicantException.class,e->{assertThat(e.code()).isEqualTo(code);assertThat(e.status().value()).isEqualTo(status);});}

 @Test void workerMissingAndUnknownRoleAreDeniedBeforeAnyApplicantQuery(){
  when(members.findById(7L)).thenReturn(Optional.of(member(7L,MemberRole.WORKER)));when(members.findById(8L)).thenReturn(Optional.empty());
  for(long id:new long[]{7,8})assertThatThrownBy(()->service.list(id,P,null,null,null)).isInstanceOf(AccessDeniedException.class);
  for(long id:new long[]{0,-1})rejects("INVALID_REQUEST",400,()->service.list(id,P,null,null,null));
  verifyNoInteractions(owned,repo);
 }
 @Test void otherEmployersPostingIsNotFoundWithoutQuery(){
  when(owned.findOwnedPosting(E,2)).thenReturn(Optional.empty());rejects("JOB_POSTING_NOT_FOUND",404,()->service.list(E,2,null,null,null));
  rejects("JOB_POSTING_NOT_FOUND",404,()->service.list(E,2,"BAD",null,null));rejects("INVALID_REQUEST",400,()->service.list(E,0,null,null,null));verifyNoInteractions(repo);
 }
 @Test void defaultsAllAndTwentyWithOwnerAndPostingInBothQueries(){
  when(repo.groups(E,P,"ALL",0,21)).thenReturn(groups(2));rowsForAny();var page=service.list(E,P,null,null,null);
  assertThat(page.jobPostingId()).isEqualTo(P);assertThat(page.hasMore()).isFalse();assertThat(page.nextCursor()).isNull();assertThat(page.items()).extracting(PostingApplicantGroupService.Person::workerId).containsExactly(501L,502L);
  verify(repo).rows(E,P,List.of(501L,502L));
 }
 @Test void samePersonAppearsOnceWithEveryReturnedDateInOrderAndGroupOrderWins(){
  when(repo.groups(E,P,"CONFIRMED",0,21)).thenReturn(List.of(new G(9,101),new G(3,102)));
  when(repo.rows(E,P,List.of(9L,3L))).thenReturn(List.of(r(3,102,11,"2026-12-20","SELECTED",null,"CONFIRMED"),r(9,101,11,"2026-12-19","PENDING",null,"PENDING"),r(9,110,12,"2026-12-21","SELECTED",null,"CONFIRMED"),r(9,120,13,"2026-12-22","NOT_SELECTED","WORKER_WITHDRAWN","WITHDRAWN")));
  var items=service.list(E,P,"CONFIRMED",null,null).items();
  assertThat(items).extracting(PostingApplicantGroupService.Person::workerId).containsExactly(9L,3L);
  assertThat(items.getFirst().dates()).extracting(PostingApplicantGroupService.DateItem::applicationId).containsExactly(101L,110L,120L);
  var last=items.getFirst().dates().getLast();assertThat(last.workStatus()).isEqualTo("WITHDRAWN");assertThat(last.status()).isEqualTo("NOT_SELECTED");assertThat(last.notSelectedReasonCode()).isEqualTo("WORKER_WITHDRAWN");assertThat(last.workDate()).isEqualTo("2026-12-22");
 }
 @Test void everyFilterIsPassedAsIsAndOthersAreRejected(){
  for(String f:List.of("ALL","PENDING","CONFIRMED","NOT_SELECTED","WITHDRAWN","CANCELLED","EARLY_ENDED","COMPLETED","UNKNOWN")){service.list(E,P,f,null,null);verify(repo).groups(E,P,f,0,21);}
  for(String f:List.of("","all","SELECTED"," ALL","X'--"))rejects("INVALID_REQUEST",400,()->service.list(E,P,f,null,null));
 }
 @Test void emptyResultDoesNotQueryRows(){when(repo.groups(E,P,"ALL",0,21)).thenReturn(List.of());var p=service.list(E,P,null,null,null);assertThat(p.items()).isEmpty();assertThat(p.hasMore()).isFalse();verify(repo,never()).rows(anyLong(),anyLong(),anyList());}
 @Test void pageBoundariesForEachSize(){
  rowsForAny();
  for(int size:new int[]{20,50,100}){
   when(repo.groups(E,P,"ALL",0,size+1)).thenReturn(groups(size));var exact=service.list(E,P,null,""+size,null);assertThat(exact.items()).hasSize(size);assertThat(exact.hasMore()).isFalse();
   when(repo.groups(E,P,"ALL",0,size+1)).thenReturn(groups(size+1));var more=service.list(E,P,null,""+size,null);assertThat(more.items()).hasSize(size);assertThat(more.hasMore()).isTrue();
   assertThat(WorkApplicantCursor.decode(more.nextCursor(),E,P,0,"ALL")).isEqualTo(100L+size);
  }
 }
 @Test void cursorContinuesAfterLastAnchorAndLastPageEnds(){
  rowsForAny();var c=WorkApplicantCursor.encode(E,P,0,"PENDING",120);when(repo.groups(E,P,"PENDING",120,21)).thenReturn(List.of(new G(600,121)));
  var p=service.list(E,P,"PENDING",null,c);assertThat(p.items()).hasSize(1);assertThat(p.nextCursor()).isNull();
 }
 @Test void foreignAndBrokenCursorsAreRejectedBeforeQuery(){
  for(String c:List.of("","***","abc","x".repeat(257),WorkApplicantCursor.encode(E,2,0,"ALL",5),WorkApplicantCursor.encode(3,P,0,"ALL",5),WorkApplicantCursor.encode(E,P,0,"PENDING",5),WorkApplicantCursor.encode(E,P,11,"ALL",5),WorkApplicantCursor.encode(E,P,0,"ALL",0),WorkApplicantCursor.encode(E,P,0,"ALL",-1),WorkApplicantCursor.encode(E,P,0,"ALL",5)+"A"))
   rejects("INVALID_CURSOR",400,()->service.list(E,P,"ALL",null,c));
  verifyNoInteractions(repo);
 }
 @Test void badLimitsAreRejected(){for(String l:List.of("","0","101","-1","1.5","abc","1000"," 20"))rejects("INVALID_REQUEST",400,()->service.list(E,P,null,l,null));verifyNoInteractions(repo);}
 @Test void missingRowsFailInsteadOfHidingAPerson(){when(repo.groups(E,P,"ALL",0,21)).thenReturn(groups(1));when(repo.rows(anyLong(),anyLong(),anyList())).thenReturn(List.of());assertThatThrownBy(()->service.list(E,P,null,null,null)).isInstanceOf(IllegalStateException.class);}
 // 응답 항목 이름 확인: 전체 연락처·이력서·전체 인원 집계가 없다.
 @Test void responseHasOnlyListFields(){
  assertThat(Arrays.stream(PostingApplicantGroupService.Page.class.getRecordComponents()).map(c->c.getName())).containsExactly("jobPostingId","items","nextCursor","hasMore");
  assertThat(Arrays.stream(PostingApplicantGroupService.Person.class.getRecordComponents()).map(c->c.getName())).containsExactly("workerId","name","maskedPhone","phoneState","dates");
  assertThat(Arrays.stream(PostingApplicantGroupService.DateItem.class.getRecordComponents()).map(c->c.getName())).containsExactly("applicationId","workScheduleId","workDate","applicationRound","status","workStatus","notSelectedReasonCode");
 }
 @Test void transactionIsReadOnlyRepeatableRead(){var t=PostingApplicantGroupService.class.getAnnotation(Transactional.class);assertThat(t.readOnly()).isTrue();assertThat(t.isolation()).isEqualTo(Isolation.REPEATABLE_READ);}
}
