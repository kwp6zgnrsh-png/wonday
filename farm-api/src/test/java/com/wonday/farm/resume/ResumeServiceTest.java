package com.wonday.farm.resume;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.wonday.farm.member.*;
import java.time.*;
import java.util.Optional;
import org.junit.jupiter.api.*;
class ResumeServiceTest {
    final MemberRepository members=mock(MemberRepository.class);
    final WorkerResumeRepository rows=mock(WorkerResumeRepository.class);
    final Member member=mock(Member.class);
    final Clock clock=Clock.fixed(Instant.parse("2026-12-03T01:02:03.123456Z"),ZoneOffset.UTC);
    final ResumeService service=new ResumeService(members,rows,clock);
    @BeforeEach void setup(){when(member.memberRole()).thenReturn(Optional.of(MemberRole.WORKER));when(members.findById(7L)).thenReturn(Optional.of(member));when(members.findByIdForResumeUpdate(7L)).thenReturn(Optional.of(member));when(rows.findById(7L)).thenReturn(Optional.empty());when(rows.saveAndFlush(any())).thenAnswer(i->i.getArgument(0));}
    ResumeService.Input input(int version,String text){return new ResumeService.Input(version,text,"",null);}
    WorkerResume saved(){var r=new WorkerResume(7);r.replace("first","",null,LocalDateTime.of(2026,12,3,0,0));return r;}
    @Test void absentReadIsPrivateEmptyVersionZero(){var v=service.get(7);assertThat(v.registered()).isFalse();assertThat(v.summary()).isEmpty();assertThat(v.vehicleOwnership()).isNull();assertThat(v.version()).isZero();verify(rows,never()).saveAndFlush(any());}
    @Test void blankAndUnspecifiedVehicleCanBeSaved(){var v=service.put(7,input(0,""));assertThat(v.registered()).isTrue();assertThat(v.version()).isEqualTo(1);assertThat(v.vehicleOwnership()).isNull();assertThat(v.updatedAt()).isEqualTo(clock.instant().atOffset(ZoneOffset.UTC));verify(members).findByIdForResumeUpdate(7L);}
    @Test void immediateIdenticalReplayDoesNotChangeVersionOrTime(){var r=saved();when(rows.findById(7L)).thenReturn(Optional.of(r));var v=service.put(7,input(0,"first"));assertThat(v.version()).isEqualTo(1);assertThat(v.updatedAt()).isEqualTo(r.updatedAt().atOffset(ZoneOffset.UTC));verify(rows,never()).saveAndFlush(any());}
    @Test void conflictCannotOverwriteExistingContent(){var r=saved();when(rows.findById(7L)).thenReturn(Optional.of(r));assertThatThrownBy(()->service.put(7,input(0,"other"))).isInstanceOfSatisfying(ResumeException.class,e->assertThat(e.code).isEqualTo("RESUME_VERSION_CONFLICT"));assertThat(r.summary()).isEqualTo("first");verify(rows,never()).saveAndFlush(any());}
    @Test void staleIdenticalContentIsNotAReplayAfterFurtherVersions(){var r=saved();r.replace("second","",null,r.updatedAt());r.replace("first","",null,r.updatedAt());when(rows.findById(7L)).thenReturn(Optional.of(r));assertThatThrownBy(()->service.put(7,input(0,"first"))).isInstanceOf(ResumeException.class);}
    @Test void currentIdenticalPutIsNoOp(){var r=saved();when(rows.findById(7L)).thenReturn(Optional.of(r));assertThat(service.put(7,input(1,"first")).version()).isEqualTo(1);verify(rows,never()).saveAndFlush(any());}
    @Test void invalidInputsAreRejected(){for(var i:new ResumeService.Input[]{input(-1,""),input(0,"a".repeat(801)),new ResumeService.Input(0,null,"",null),new ResumeService.Input(0,"","","UNKNOWN")})assertThatThrownBy(()->service.put(7,i)).isInstanceOf(ResumeException.class);verifyNoInteractions(rows);}
    @Test void databaseRoleIsRechecked(){when(member.memberRole()).thenReturn(Optional.of(MemberRole.EMPLOYER));assertThatThrownBy(()->service.get(7)).isInstanceOf(ResumeException.class);assertThatThrownBy(()->service.put(7,input(0,""))).isInstanceOf(ResumeException.class);verifyNoInteractions(rows);}
    // 단위 검증 보완(검증자 작성, 2026-12-03). 위 검사와 기대값은 바꾸지 않았다.
    WorkerResume stored(int version,String summary){var r=new WorkerResume(7);for(int i=1;i<=version;i++)r.replace(i==version?summary:"v"+i,"exp","OWNED",LocalDateTime.of(2026,12,1,0,0));when(rows.findById(7L)).thenReturn(Optional.of(r));return r;}
    ResumeException fails(ResumeService.Input i){return catchThrowableOfType(ResumeException.class,()->service.put(7,i));}
    void untouched(WorkerResume r,int version,String summary){assertThat(r.version()).isEqualTo(version);assertThat(r.summary()).isEqualTo(summary);assertThat(r.experience()).isEqualTo("exp");assertThat(r.vehicleOwnership()).isEqualTo("OWNED");assertThat(r.updatedAt()).isEqualTo(LocalDateTime.of(2026,12,1,0,0));verify(rows,never()).saveAndFlush(any());}
    @Test void readNeverLocksAndUsesOnlyGivenMember(){service.get(7);verify(members).findById(7L);verify(members,never()).findByIdForResumeUpdate(anyLong());verify(rows).findById(7L);verifyNoMoreInteractions(rows);}
    @Test void writeLocksMemberBeforeReadingResume(){service.put(7,input(0,"x"));var order=inOrder(members,rows);order.verify(members).findByIdForResumeUpdate(7L);order.verify(rows).findById(7L);order.verify(rows).saveAndFlush(any());verify(members,never()).findById(anyLong());}
    @Test void unknownMemberMissingRoleOrBadIdIsForbidden(){when(members.findById(8L)).thenReturn(Optional.empty());when(members.findByIdForResumeUpdate(8L)).thenReturn(Optional.empty());
        for(long id:new long[]{8,0,-1}){assertThatThrownBy(()->service.get(id)).isInstanceOfSatisfying(ResumeException.class,e->{assertThat(e.status.value()).isEqualTo(403);assertThat(e.code).isEqualTo("WORKER_ROLE_REQUIRED");});assertThatThrownBy(()->service.put(id,input(0,""))).isInstanceOf(ResumeException.class);}
        when(member.memberRole()).thenReturn(Optional.empty());assertThatThrownBy(()->service.get(7)).isInstanceOf(ResumeException.class);verifyNoInteractions(rows);}
    @Test void limitsAreUtf16CodeUnitsAndWhitespaceIsKept(){var face="😀";
        assertThat(service.put(7,new ResumeService.Input(0,face.repeat(400)," 첫 줄\r\n둘째 ","NOT_OWNED")).experience()).isEqualTo(" 첫 줄\r\n둘째 ");
        assertThat(service.put(7,new ResumeService.Input(0,"가".repeat(800),"나".repeat(800),"OWNED")).summary()).hasSize(800);
        assertThat(fails(new ResumeService.Input(0,face.repeat(400)+"a","",null)).code).isEqualTo("INVALID_RESUME");assertThat(fails(new ResumeService.Input(0,"","a".repeat(801),null)).status.value()).isEqualTo(400);}
    @Test void invalidValuesNeverLockOrRead(){for(var i:new ResumeService.Input[]{null,new ResumeService.Input(null,"","",null),new ResumeService.Input(0,"",null,null),new ResumeService.Input(0,"","",""),new ResumeService.Input(0,"","","owned"),new ResumeService.Input(0,"",""," OWNED")})assertThat(fails(i).code).isEqualTo("INVALID_RESUME");verifyNoInteractions(rows,members);}
    @Test void firstWriteWithNonZeroVersionConflicts(){assertThat(fails(input(1,"x")).code).isEqualTo("RESUME_VERSION_CONFLICT");verify(rows,never()).saveAndFlush(any());}
    @Test void normalReplaceIncreasesOnceAndStoresMicrosecondUtc(){var r=stored(3,"old");var v=service.put(7,new ResumeService.Input(3,"new","","NOT_OWNED"));assertThat(v.version()).isEqualTo(4);assertThat(v.summary()).isEqualTo("new");assertThat(v.vehicleOwnership()).isEqualTo("NOT_OWNED");assertThat(v.updatedAt().toInstant()).isEqualTo(clock.instant());verify(rows,times(1)).saveAndFlush(r);}
    @Test void replayOnlyForImmediatelyPreviousVersionWithEveryFieldSame(){var r=stored(3,"now");
        assertThat(service.put(7,new ResumeService.Input(2,"now","exp","OWNED")).version()).isEqualTo(3);
        for(var i:new ResumeService.Input[]{new ResumeService.Input(1,"now","exp","OWNED"),new ResumeService.Input(0,"now","exp","OWNED"),new ResumeService.Input(4,"now","exp","OWNED"),new ResumeService.Input(2,"now","exp",null),new ResumeService.Input(2,"now","other","OWNED"),new ResumeService.Input(2,"now ","exp","OWNED")})assertThat(fails(i).code).isEqualTo("RESUME_VERSION_CONFLICT");
        untouched(r,3,"now");}
    @Test void sameVersionNoOpKeepsTime(){var r=stored(2,"now");var v=service.put(7,new ResumeService.Input(2,"now","exp","OWNED"));assertThat(v.updatedAt().toLocalDateTime()).isEqualTo(LocalDateTime.of(2026,12,1,0,0));untouched(r,2,"now");}
    @Test void conflictKeepsContentVersionAndTime(){var r=stored(2,"now");assertThat(fails(input(1,"other")).status.value()).isEqualTo(409);assertThat(fails(input(3,"other")).code).isEqualTo("RESUME_VERSION_CONFLICT");untouched(r,2,"now");}
    @Test void exhaustedVersionDoesNotOverflow(){var r=mock(WorkerResume.class);when(r.version()).thenReturn(Integer.MAX_VALUE);when(r.summary()).thenReturn("a");when(r.experience()).thenReturn("");when(r.updatedAt()).thenReturn(LocalDateTime.of(2026,12,1,0,0));when(rows.findById(7L)).thenReturn(Optional.of(r));
        assertThat(fails(input(Integer.MAX_VALUE,"b")).code).isEqualTo("RESUME_VERSION_EXHAUSTED");assertThat(service.put(7,input(Integer.MAX_VALUE,"a")).version()).isEqualTo(Integer.MAX_VALUE);assertThat(service.put(7,input(Integer.MAX_VALUE-1,"a")).version()).isEqualTo(Integer.MAX_VALUE);verify(r,never()).replace(any(),any(),any(),any());verify(rows,never()).saveAndFlush(any());}
    @Test void databaseFailurePropagatesInsteadOfSuccess(){when(rows.saveAndFlush(any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("x"));assertThatThrownBy(()->service.put(7,input(0,"x"))).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);}
    @Test void lockAndTransactionDeclarations()throws Exception{var m=MemberRepository.class.getMethod("findByIdForResumeUpdate",long.class);assertThat(m.getAnnotation(org.springframework.data.jpa.repository.Lock.class).value()).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        var put=ResumeService.class.getMethod("put",long.class,ResumeService.Input.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class);assertThat(put).isNotNull();assertThat(put.readOnly()).isFalse();assertThat(ResumeService.class.getMethod("get",long.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class).readOnly()).isTrue();}
}
