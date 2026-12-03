package com.wonday.farm.application.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

import com.wonday.farm.application.dto.ApplicationWithdrawalResponse;
import com.wonday.farm.application.entity.ApplicationReceipt;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.exception.ApplicationException;
import com.wonday.farm.application.repository.ApplicationReceiptRepository;
import com.wonday.farm.application.repository.ApplicationRequestLockRepository;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ApplicationWithdrawalService {
    private final MemberRepository members;
    private final ApplicationRequestLockRepository locks;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final JobApplicationRepository applications;
    private final WorkSelectionRepository assignments;
    private final ApplicationReceiptRepository receipts;
    private final Clock clock;
    private final JsonMapper mapper = JsonMapper.builder()
        .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS).build();

    public ApplicationWithdrawalService(MemberRepository members, ApplicationRequestLockRepository locks,
            JobPostingRepository postings, WorkScheduleRepository schedules, JobApplicationRepository applications,
            WorkSelectionRepository assignments, ApplicationReceiptRepository receipts, @Qualifier("jobClock") Clock clock) {
        this.members=members; this.locks=locks; this.postings=postings; this.schedules=schedules;
        this.applications=applications; this.assignments=assignments; this.receipts=receipts; this.clock=clock;
    }

    // APP-02 외부 키는 UUID v4만 허용한다. 이 내부 이름공간은 외부 키와 충돌하지 않는다.
    static String receiptKey(long applicationId) { return "withdrawal:" + applicationId; }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationWithdrawalResponse.Preview preview(long workerId, long applicationId) {
        var scope=scope(workerId, applicationId);
        var receipt=previous(workerId, scope);
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        String reason=receipt!=null ? "ALREADY_WITHDRAWN" : unavailable(scope, now);
        return new ApplicationWithdrawalResponse.Preview(applicationId, scope.posting().getId(), scope.schedule().getId(),
            scope.application().getApplicationRound(), scope.posting().getTitle(), scope.schedule().getWorkDate(),
            scope.schedule().getPlannedStartAt(), scope.schedule().getPlannedEndAt(), scope.posting().getTimeZone(),
            reason==null, reason, now, receipt);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ApplicationWithdrawalResponse withdraw(long workerId, long applicationId) {
        var scope=scope(workerId, applicationId);
        // 과거 회차·시작 시각·현재 모집 상태보다 최초 성공 영수증을 먼저 확인한다.
        var previous=previous(workerId, scope);
        if(previous!=null) return previous;
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        String reason=unavailable(scope, now);
        if(reason!=null) throw ApplicationException.conflict(reason, "지원 상태가 변경됐거나 취소할 수 없는 시점입니다. 최신 상세를 확인해 주세요.");
        scope.application().withdrawByWorker();
        var result=new ApplicationWithdrawalResponse(applicationId, scope.posting().getId(), scope.schedule().getId(),
            scope.application().getApplicationRound(), "WITHDRAWN", now);
        applications.saveAndFlush(scope.application());
        receipts.saveAndFlush(new ApplicationReceipt(workerId, receiptKey(applicationId), scope.posting().getId(),
            fingerprint(applicationId), mapper.writeValueAsString(result), LocalDateTime.ofInstant(now, ZoneOffset.UTC)));
        return result;
    }

    private Scope scope(long workerId, long applicationId) {
        if(applicationId<=0) throw ApplicationException.invalidRequest();
        members.findById(workerId).filter(m->m.memberRole().orElse(null)==MemberRole.WORKER)
            .orElseThrow(()->new AccessDeniedException("Worker role required"));
        locks.ensureExists(workerId);
        locks.lockWorker(workerId).orElseThrow(ApplicationException::unavailable);
        var location=applications.findOwnedLocation(workerId, applicationId).orElseThrow(ApplicationWithdrawalService::notFound);
        // 선정/마감/재지원과 공고 → 일정 → 지원 → 약정의 잠금 순서를 공유한다.
        var posting=postings.findByIdForUpdate(location.getPostingId()).orElseThrow(ApplicationWithdrawalService::notFound);
        var schedule=schedules.findByIdAndJobPosting_Id(location.getScheduleId(), posting.getId()).orElseThrow(ApplicationWithdrawalService::notFound);
        var app=applications.findScopedForUpdate(applicationId, schedule.getId())
            .filter(a->a.getWorkerId()==workerId).orElseThrow(ApplicationWithdrawalService::notFound);
        boolean assigned=assignments.findByApplicationForUpdate(applicationId).isPresent();
        return new Scope(posting,schedule,app,assigned);
    }

    private ApplicationWithdrawalResponse previous(long workerId, Scope scope) {
        return receipts.findByWorkerIdAndRequestKey(workerId,receiptKey(scope.application().getId())).map(saved->{
            var result=mapper.readValue(saved.getResponsePayload(),ApplicationWithdrawalResponse.class);
            if(saved.getJobPostingId()!=scope.posting().getId() || !saved.getRequestFingerprint().equals(fingerprint(scope.application().getId()))
                    || result.applicationId()!=scope.application().getId() || result.jobPostingId()!=scope.posting().getId()
                    || result.workScheduleId()!=scope.schedule().getId() || result.applicationRound()!=scope.application().getApplicationRound()
                    || !"WITHDRAWN".equals(result.status()) || result.withdrawnAt()==null) throw new IllegalStateException("Invalid withdrawal receipt");
            return result;
        }).orElse(null);
    }

    private static String unavailable(Scope scope, Instant now) {
        var app=scope.application();
        if(scope.assigned()) return "APPLICATION_ALREADY_SELECTED";
        if(!app.isCurrent()) return "APPLICATION_NOT_CURRENT";
        if(!"PENDING".equals(app.getStatus())) return "APPLICATION_NOT_PENDING";
        if(scope.schedule().getStatus()==WorkSchedule.Status.REMOVED) return "SCHEDULE_REMOVED";
        try {
            var start=scope.schedule().getPlannedStartAt();
            var offsets=ZoneId.of(scope.posting().getTimeZone()).getRules().getValidOffsets(start);
            if(offsets.size()!=1) return "WORK_TERMS_UNAVAILABLE";
            if(!now.isBefore(start.toInstant(offsets.getFirst()))) return "SCHEDULE_STARTED";
        } catch(RuntimeException ex) { return "WORK_TERMS_UNAVAILABLE"; }
        return null;
    }
    private static String fingerprint(long id) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(receiptKey(id).getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static ApplicationException notFound() { return new ApplicationException(HttpStatus.NOT_FOUND,"APPLICATION_NOT_FOUND","본인의 지원 내역을 찾을 수 없습니다."); }
    private record Scope(JobPosting posting, WorkSchedule schedule, JobApplication application, boolean assigned) {}
}
