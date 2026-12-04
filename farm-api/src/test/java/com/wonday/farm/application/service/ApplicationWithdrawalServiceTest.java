package com.wonday.farm.application.service;

import static com.wonday.farm.application.testsupport.ApplicationTestData.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import com.wonday.farm.application.entity.*;
import com.wonday.farm.application.exception.ApplicationException;
import com.wonday.farm.application.repository.*;
import com.wonday.farm.application.validation.ApplicationRequestValidator;
import com.wonday.farm.job.entity.*;
import com.wonday.farm.job.repository.*;
import com.wonday.farm.member.*;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// Repository mock 단위 테스트다. 실제 DB 잠금·트랜잭션 롤백은 실행하지 않는다.
class ApplicationWithdrawalServiceTest {
    final MemberRepository members=mock(MemberRepository.class);
    final ApplicationRequestLockRepository locks=mock(ApplicationRequestLockRepository.class);
    final JobPostingRepository postings=mock(JobPostingRepository.class);
    final WorkScheduleRepository schedules=mock(WorkScheduleRepository.class);
    final JobApplicationRepository applications=mock(JobApplicationRepository.class);
    final WorkSelectionRepository assignments=mock(WorkSelectionRepository.class);
    final ApplicationReceiptRepository receipts=mock(ApplicationReceiptRepository.class);
    final Map<String,ApplicationReceipt> saved=new HashMap<>();
    final Instant now=Instant.parse("2026-12-01T01:02:03.123456789Z");
    JobPosting posting;
    WorkSchedule schedule;
    JobApplication app;
    ApplicationWithdrawalService at(Instant instant) {
        return new ApplicationWithdrawalService(members,locks,postings,schedules,applications,assignments,receipts,Clock.fixed(instant,ZoneOffset.UTC));
    }
    @BeforeEach void setup(){
        posting=posting(POSTING_ID,3);
        schedule=schedule(posting,201,LocalDate.parse("2026-12-10"),1);
        app=existing(301,201,1,"PENDING",LocalDateTime.parse("2026-11-30T00:00:00"));
        when(members.findById(WORKER_ID)).thenReturn(Optional.of(member(WORKER_ID,MemberRole.WORKER)));
        when(locks.lockWorker(WORKER_ID)).thenReturn(Optional.of(BeanUtils.instantiateClass(ApplicationRequestLock.class)));
        var location=mock(JobApplicationRepository.OwnedLocation.class);
        when(location.getPostingId()).thenReturn(POSTING_ID);when(location.getScheduleId()).thenReturn(201L);
        when(applications.findOwnedLocation(WORKER_ID,301)).thenReturn(Optional.of(location));
        when(postings.findByIdForUpdate(POSTING_ID)).thenReturn(Optional.of(posting));
        when(schedules.findByIdAndJobPosting_Id(201,POSTING_ID)).thenReturn(Optional.of(schedule));
        when(applications.findScopedForUpdate(301,201)).thenReturn(Optional.of(app));
        when(assignments.findByApplicationForUpdate(301)).thenReturn(Optional.empty());
        when(receipts.findByWorkerIdAndRequestKey(eq(WORKER_ID),anyString())).thenAnswer(i->Optional.ofNullable(saved.get(i.getArgument(1))));
        when(receipts.saveAndFlush(any())).thenAnswer(i->{ApplicationReceipt receipt=i.getArgument(0);saved.put(receipt.getRequestKey(),receipt);return receipt;});
    }
    @Test void withdrawalPreservesOriginalRoundAndTimestampAndCountsAsCurrent(){
        var applied=app.getAppliedAtUtc();
        var result=at(now).withdraw(WORKER_ID,301);
        assertThat(result.status()).isEqualTo("WITHDRAWN");
        assertThat(result.withdrawnAt()).isEqualTo(Instant.parse("2026-12-01T01:02:03.123456Z"));
        assertThat(app.getStatus()).isEqualTo("NOT_SELECTED");
        assertThat(app.getNotSelectedReasonCode()).isEqualTo("WORKER_WITHDRAWN");
        assertThat(app.getApplicationRound()).isEqualTo(1);
        assertThat(app.getAppliedAtUtc()).isEqualTo(applied);
        assertThat(app.isCurrent()).isTrue();
        verify(applications).saveAndFlush(app);
        verify(receipts).saveAndFlush(any());
    }
    @Test void previewUsesServerClockAndDoesNotCreateReceipt(){
        assertThat(at(now).preview(WORKER_ID,301).canWithdraw()).isTrue();
        var start=Instant.parse("2026-12-10T00:00:00Z");
        assertThat(at(start).preview(WORKER_ID,301).unavailableReason()).isEqualTo("SCHEDULE_STARTED");
        verify(receipts,never()).saveAndFlush(any());verify(applications,never()).saveAndFlush(any());
    }
    @Test void pausedDateStillAllowsWithdrawal(){
        ReflectionTestUtils.setField(schedule,"status",WorkSchedule.Status.PAUSED);
        assertThat(at(now).withdraw(WORKER_ID,301).status()).isEqualTo("WITHDRAWN");
    }
    @Test void replayAfterReapplicationAndStartReturnsOriginalReceiptWithoutChangingNewRound(){
        var original=at(now).withdraw(WORKER_ID,301);
        app.retireForReapplication();
        var newer=new JobApplication(WORKER_ID,201,2,1,LocalDateTime.now(Clock.fixed(now,ZoneOffset.UTC)));
        var repeated=at(Instant.parse("2027-01-01T00:00:00Z")).withdraw(WORKER_ID,301);
        assertThat(repeated).isEqualTo(original);
        assertThat(at(now).preview(WORKER_ID,301).receipt()).isEqualTo(original);
        assertThat(newer.getStatus()).isEqualTo("PENDING");assertThat(newer.isCurrent()).isTrue();
        verify(applications,times(1)).saveAndFlush(any());
        verify(receipts,times(1)).saveAndFlush(any());
    }
    @Test void selectedAssignmentWinsRaceEvenIfApplicationWasPending(){
        when(assignments.findByApplicationForUpdate(301)).thenReturn(Optional.of(BeanUtils.instantiateClass(WorkAssignment.class)));
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOfSatisfying(ApplicationException.class,
            e->assertThat(e.code()).isEqualTo("APPLICATION_ALREADY_SELECTED"));
        verify(applications,never()).saveAndFlush(any());verify(receipts,never()).saveAndFlush(any());
    }
    @Test void removedDateAndOtherOwnersCannotBeWithdrawn(){
        ReflectionTestUtils.setField(schedule,"status",WorkSchedule.Status.REMOVED);
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOfSatisfying(ApplicationException.class,
            e->assertThat(e.code()).isEqualTo("SCHEDULE_REMOVED"));
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,999)).isInstanceOfSatisfying(ApplicationException.class,
            e->assertThat(e.status().value()).isEqualTo(404));
        verify(receipts,never()).saveAndFlush(any());
    }
    @Test void employerCannotReadOrWriteWithdrawal(){
        when(members.findById(WORKER_ID)).thenReturn(Optional.of(member(WORKER_ID,MemberRole.EMPLOYER)));
        assertThatThrownBy(()->at(now).preview(WORKER_ID,301)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(locks,postings,schedules,applications,assignments,receipts);
    }
    @Test void internalReceiptNamespaceCannotBeSuppliedAsApplyRequestKey(){
        assertThat(ApplicationWithdrawalService.receiptKey(Long.MAX_VALUE)).hasSizeLessThanOrEqualTo(36);
        assertThatThrownBy(()->ApplicationRequestValidator.requestKey(ApplicationWithdrawalService.receiptKey(301)))
            .isInstanceOf(ApplicationException.class);
    }
    @Test void reapplicationUsesNewApplicationAndRoundLeavingWithdrawalReceiptUntouched(){
        var withdrawn=at(now).withdraw(WORKER_ID,301);
        when(applications.findCurrentForUpdate(WORKER_ID,201)).thenReturn(Optional.of(app));
        when(applications.maxRound(WORKER_ID,201)).thenReturn(1);
        when(applications.saveAllAndFlush(anyList())).thenAnswer(i->{
            List<JobApplication> list=i.getArgument(0);
            for(var row:list)if(row.getId()==null)ReflectionTestUtils.setField(row,"id",302L);
            return list;
        });
        var apply=new JobApplicationService(members,postings,schedules,applications,locks,receipts,new ApplicationReceiptCodec(),Clock.fixed(now,ZoneOffset.UTC));
        var result=apply.apply(WORKER_ID,POSTING_ID,KEY,request(201,1));
        assertThat(result.body().applications().getFirst().applicationId()).isEqualTo(302L);
        assertThat(result.body().applications().getFirst().applicationRound()).isEqualTo(2);
        assertThat(app.isCurrent()).isFalse();assertThat(app.getNotSelectedReasonCode()).isEqualTo("WORKER_WITHDRAWN");
        assertThat(at(now).withdraw(WORKER_ID,301)).isEqualTo(withdrawn);
    }

    // 아래는 검증자 보강(2026-12-03).
    private void refused(Instant when,String code){
        var status=app.getStatus();
        assertThat(at(when).preview(WORKER_ID,301).canWithdraw()).isFalse();
        assertThat(at(when).preview(WORKER_ID,301).unavailableReason()).isEqualTo(code);
        assertThatThrownBy(()->at(when).withdraw(WORKER_ID,301)).isInstanceOfSatisfying(ApplicationException.class,e->{
            assertThat(e.status().value()).isEqualTo(409);assertThat(e.code()).isEqualTo(code);});
        assertThat(app.getStatus()).isEqualTo(status);assertThat(app.getNotSelectedReasonCode()).isNull();
        verify(applications,never()).saveAndFlush(any());verify(receipts,never()).saveAndFlush(any());
    }
    @Test void serverStartBoundaryIsExclusiveToTheMicrosecond(){
        var start=Instant.parse("2026-12-10T00:00:00Z");
        refused(start,"SCHEDULE_STARTED");refused(start.plusSeconds(1),"SCHEDULE_STARTED");
        assertThat(at(start.minusNanos(1000)).withdraw(WORKER_ID,301).status()).isEqualTo("WITHDRAWN");
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"SELECTED","NOT_SELECTED","CANCELLED","pending","UNKNOWN"})
    void onlyExactPendingIsAllowed(String status){ReflectionTestUtils.setField(app,"status",status);refused(now,"APPLICATION_NOT_PENDING");}
    @Test void pastRoundIsRefused(){app.retireForReapplication();refused(now,"APPLICATION_NOT_CURRENT");}
    @Test void removedIsRefused(){ReflectionTestUtils.setField(schedule,"status",WorkSchedule.Status.REMOVED);refused(now,"SCHEDULE_REMOVED");}
    @Test void missingStartIsUnavailable(){ReflectionTestUtils.setField(schedule,"plannedStartAt",null);refused(now,"WORK_TERMS_UNAVAILABLE");}
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(strings={""," ","Nowhere/City"})
    void unreadableTimeZoneIsUnavailable(String zone){ReflectionTestUtils.setField(posting,"timeZone",zone);refused(now,"WORK_TERMS_UNAVAILABLE");}
    @Test void ambiguousOrMissingLocalTimeIsUnavailable(){
        ReflectionTestUtils.setField(posting,"timeZone","America/New_York");
        ReflectionTestUtils.setField(schedule,"plannedStartAt",LocalDateTime.parse("2027-11-07T01:30:00"));refused(now,"WORK_TERMS_UNAVAILABLE");
        ReflectionTestUtils.setField(schedule,"plannedStartAt",LocalDateTime.parse("2027-03-14T02:30:00"));refused(now,"WORK_TERMS_UNAVAILABLE");
    }
    @Test void selectionFirstWinsInPreviewToo(){
        ReflectionTestUtils.setField(app,"status","SELECTED");
        when(assignments.findByApplicationForUpdate(301)).thenReturn(Optional.of(BeanUtils.instantiateClass(WorkAssignment.class)));
        refused(now,"APPLICATION_ALREADY_SELECTED");
    }
    @Test void rowOwnedByAnotherWorkerAfterLockIs404(){
        ReflectionTestUtils.setField(app,"workerId",99L);
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOfSatisfying(ApplicationException.class,e->assertThat(e.status().value()).isEqualTo(404));
        verify(applications,never()).saveAndFlush(any());verifyNoInteractions(receipts);
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs={0,-1})
    void nonPositiveIdIsRejectedBeforeAnyLookup(long id){
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,id)).isInstanceOfSatisfying(ApplicationException.class,e->assertThat(e.status().value()).isEqualTo(400));
        verifyNoInteractions(members,locks,applications,receipts);
    }
    @Test void missingWorkerLockIs503AndReadsNothing(){
        when(locks.lockWorker(WORKER_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOfSatisfying(ApplicationException.class,e->assertThat(e.status().value()).isEqualTo(503));
        verifyNoInteractions(postings,schedules,assignments,receipts);
    }
    @Test void lockOrderThenReceiptThenClockThenWrites(){
        var clock=mock(Clock.class);when(clock.instant()).thenReturn(now);
        new ApplicationWithdrawalService(members,locks,postings,schedules,applications,assignments,receipts,clock).withdraw(WORKER_ID,301);
        var order=inOrder(locks,postings,schedules,applications,assignments,receipts,clock);
        order.verify(locks).ensureExists(WORKER_ID);order.verify(locks).lockWorker(WORKER_ID);order.verify(applications).findOwnedLocation(WORKER_ID,301);
        order.verify(postings).findByIdForUpdate(POSTING_ID);order.verify(schedules).findByIdAndJobPosting_Id(201,POSTING_ID);
        order.verify(applications).findScopedForUpdate(301,201);order.verify(assignments).findByApplicationForUpdate(301);
        order.verify(receipts).findByWorkerIdAndRequestKey(WORKER_ID,"withdrawal:301");order.verify(clock).instant();
        order.verify(applications).saveAndFlush(app);order.verify(receipts).saveAndFlush(any());
        verify(clock,times(1)).instant();
    }
    @Test void onlyStatusAndReasonChange(){
        var other=existing(300,202,1,"PENDING",LocalDateTime.parse("2026-11-29T00:00:00"));
        var terms=app.getAppliedTermsVersion();var version=schedule.getTermsVersion();var scheduleStatus=schedule.getStatus();
        at(now).withdraw(WORKER_ID,301);
        assertThat(app.getAppliedTermsVersion()).isEqualTo(terms);assertThat(app.getWorkScheduleId()).isEqualTo(201);
        assertThat(ReflectionTestUtils.getField(app,"recruitmentClosureId")).isNull();
        assertThat(schedule.getTermsVersion()).isEqualTo(version);assertThat(schedule.getStatus()).isEqualTo(scheduleStatus);
        assertThat(other.getStatus()).isEqualTo("PENDING");
        verify(applications,times(1)).saveAndFlush(any());verify(applications,never()).saveAllAndFlush(any());
        verify(postings,never()).save(any());verify(schedules,never()).save(any());verify(assignments,never()).save(any());
    }
    @Test void replayIgnoresLaterRemovalSelectionAndTermsLoss(){
        var first=at(now).withdraw(WORKER_ID,301);
        ReflectionTestUtils.setField(schedule,"status",WorkSchedule.Status.REMOVED);ReflectionTestUtils.setField(posting,"timeZone",null);
        for(int i=0;i<3;i++)assertThat(at(now.plusSeconds(i)).withdraw(WORKER_ID,301)).isEqualTo(first);
        var p=at(now).preview(WORKER_ID,301);assertThat(p.receipt()).isEqualTo(first);assertThat(p.canWithdraw()).isFalse();assertThat(p.unavailableReason()).isEqualTo("ALREADY_WITHDRAWN");
        verify(receipts,times(1)).saveAndFlush(any());
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"requestFingerprint,x","jobPostingId,999","payload,\"applicationId\":301>\"applicationId\":302","payload,\"applicationRound\":1>\"applicationRound\":2","payload,WITHDRAWN>CANCELLED","payload,\"workScheduleId\":201>\"workScheduleId\":202"})
    void damagedStoredReceiptIsNeverReturned(String field,String value){
        at(now).withdraw(WORKER_ID,301);var stored=saved.get("withdrawal:301");
        if(field.equals("payload")){var p=value.split(">");assertThat(stored.getResponsePayload()).contains(p[0]);ReflectionTestUtils.setField(stored,"responsePayload",stored.getResponsePayload().replace(p[0],p[1]));}
        else if(field.equals("jobPostingId"))ReflectionTestUtils.setField(stored,field,Long.parseLong(value));
        else ReflectionTestUtils.setField(stored,field,value);
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(()->at(now).preview(WORKER_ID,301)).isInstanceOf(IllegalStateException.class);
        verify(receipts,times(1)).saveAndFlush(any());
    }
    @Test void saveFailuresPropagateForRollback(){
        var failure=new org.springframework.dao.DataIntegrityViolationException("x");
        doThrow(failure).when(receipts).saveAndFlush(any());
        assertThatThrownBy(()->at(now).withdraw(WORKER_ID,301)).isSameAs(failure);
    }
    @Test void bothOperationsAreTransactionalReadCommitted() throws Exception {
        for(var name:List.of("preview","withdraw")){
            var tx=ApplicationWithdrawalService.class.getMethod(name,long.class,long.class).getAnnotation(org.springframework.transaction.annotation.Transactional.class);
            assertThat(tx).isNotNull();assertThat(tx.readOnly()).isFalse();
            assertThat(tx.isolation()).isEqualTo(org.springframework.transaction.annotation.Isolation.READ_COMMITTED);
        }
    }
    @Test void entityGuardRefusesNonPendingOrPastRound(){
        app.withdrawByWorker();assertThatThrownBy(app::withdrawByWorker).isInstanceOf(IllegalStateException.class);
        var past=existing(302,201,1,"PENDING",LocalDateTime.parse("2026-11-30T00:00:00"));past.retireForReapplication();
        assertThatThrownBy(past::withdrawByWorker).isInstanceOf(IllegalStateException.class);
    }
    // 저장할 값이 DB의 최종 CHECK 제약이 허용하는 사유인지 마이그레이션 글자로만 확인한다. DB는 실행하지 않는다.
    @Test void databaseReasonConstraintAllowsWorkerWithdrawn() throws Exception {
        at(now).withdraw(WORKER_ID,301);
        var files=new java.util.ArrayList<>(Arrays.asList(new org.springframework.core.io.support.PathMatchingResourcePatternResolver().getResources("classpath*:db/migration/V*.sql")));
        files.sort(Comparator.comparingInt(f->Integer.parseInt(f.getFilename().replaceFirst("V(\\d+)__.*","$1"))));
        String latest=null;
        var check=java.util.regex.Pattern.compile("CHECK\\s*\\(not_selected_reason_code IS NULL OR(.*?)\\)\\)\\s*[,;]",java.util.regex.Pattern.DOTALL);
        for(var f:files){var m=check.matcher(f.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));while(m.find())if(m.group(1).contains("NOT_SELECTED"))latest=f.getFilename()+": "+m.group(1);}
        assertThat(latest).isNotNull().contains("'"+app.getNotSelectedReasonCode()+"'");
    }
}
