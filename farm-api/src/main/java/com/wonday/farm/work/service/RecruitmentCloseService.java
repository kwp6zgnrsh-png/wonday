package com.wonday.farm.work.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.RecruitmentClosePreviewResponse;
import com.wonday.farm.work.dto.RecruitmentCloseRequest;
import com.wonday.farm.work.dto.RecruitmentCloseResponse;
import com.wonday.farm.work.entity.RecruitmentClosure;
import com.wonday.farm.work.entity.RecruitmentCloseReceipt;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.repository.RecruitmentClosureRepository;
import com.wonday.farm.work.repository.RecruitmentCloseReceiptRepository;
import com.wonday.farm.work.repository.RecruitmentCloseRequestLockRepository;
import com.wonday.farm.work.repository.RecruitmentCloseTargetsRepository;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecruitmentCloseService {
    private com.wonday.farm.notification.NotificationWriter notifications;
    @org.springframework.beans.factory.annotation.Autowired
    public void setNotifications(com.wonday.farm.notification.NotificationWriter notifications){this.notifications=notifications;}

    private static final ZoneOffset DISPLAY_OFFSET = ZoneOffset.ofHours(9);
    private final MemberRepository members;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final RecruitmentCloseTargetsRepository targets;
    private final RecruitmentCloseRequestLockRepository requestLocks;
    private final RecruitmentClosureRepository closures;
    private final RecruitmentCloseReceiptRepository receipts;
    private final RecruitmentCloseCodec codec;
    private final Clock clock;

    public RecruitmentCloseService(MemberRepository members, JobPostingRepository postings, WorkScheduleRepository schedules,
            RecruitmentCloseTargetsRepository targets, RecruitmentCloseRequestLockRepository requestLocks,
            RecruitmentClosureRepository closures, RecruitmentCloseReceiptRepository receipts, RecruitmentCloseCodec codec,
            @Qualifier("jobClock") Clock clock) {
        this.members = members; this.postings = postings; this.schedules = schedules; this.targets = targets;
        this.requestLocks = requestLocks; this.closures = closures; this.receipts = receipts; this.codec = codec; this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RecruitmentClosePreviewResponse preview(long employerId, long postingId, long scheduleId) {
        requireEmployer(employerId, postingId, scheduleId);
        var schedule = targets.findOwnedSchedule(employerId, postingId, scheduleId).orElseThrow(() ->
            RecruitmentCloseException.missing("WORK_SCHEDULE_NOT_FOUND", "본인 공고의 일정을 찾을 수 없습니다."));
        var snapshot = snapshot(schedule, false);
        return new RecruitmentClosePreviewResponse(postingId, scheduleId, schedule.getWorkDate(), schedule.getStatus(),
            snapshot.version(), snapshot.confirmedCount(), snapshot.pendingCount(),
            snapshot.entries().stream().map(RecruitmentCloseTargets.Entry::view).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecruitmentCloseResponse close(long employerId, long postingId, long scheduleId,
            String requestKey, RecruitmentCloseRequest request) {
        String key = RecruitmentCloseInput.requestKey(requestKey);
        String expected = RecruitmentCloseInput.version(request);
        String fingerprint = RecruitmentCloseInput.fingerprint(postingId, scheduleId, expected);
        requireEmployer(employerId, postingId, scheduleId);

        // 고용주 요청 → 공고 → 일정 → 현재 지원 → 근무 → 변경 순서다.
        // 보험 스트림·개인 변경 버전은 읽거나 발행하지 않는다.
        requestLocks.ensureExists(employerId);
        requestLocks.lockEmployer(employerId).orElseThrow(RecruitmentCloseException::unavailable);
        postings.findOwnedForUpdate(postingId, employerId).orElseThrow(() ->
            RecruitmentCloseException.missing("JOB_POSTING_NOT_FOUND", "본인 공고를 찾을 수 없습니다."));
        var schedule = schedules.findByIdAndJobPosting_Id(scheduleId, postingId).orElseThrow(() ->
            RecruitmentCloseException.missing("WORK_SCHEDULE_NOT_FOUND", "해당 공고의 일정을 찾을 수 없습니다."));

        var previous = receipts.findByEmployerIdAndRequestKey(employerId, key);
        if (previous.isPresent()) {
            var receipt = previous.get();
            if (receipt.getJobPostingId() != postingId || receipt.getWorkScheduleId() != scheduleId
                    || !fingerprint.equals(receipt.getRequestFingerprint())) {
                throw RecruitmentCloseException.conflict("IDEMPOTENCY_KEY_CONFLICT",
                    "성공한 요청 키에 다른 내용을 보낼 수 없습니다. 새 요청 키를 사용해 주세요.");
            }
            var stored = codec.decode(receipt.getResponsePayload());
            validateStored(receipt, stored, postingId, scheduleId);
            // 재개·모집 취소·명단 변경 이후에도 과거 요청의 결과만 반환하며 현재 상태를 다시 닫지 않는다.
            return stored;
        }
        if (schedule.getStatus() == WorkSchedule.Status.REMOVED) {
            throw RecruitmentCloseException.conflict("RECRUITMENT_CANCELLED", "모집 취소된 날짜에는 새 마감을 요청할 수 없습니다.");
        }
        if (!Set.of(WorkSchedule.Status.OPEN, WorkSchedule.Status.PAUSED, WorkSchedule.Status.CLOSED).contains(schedule.getStatus())) {
            throw RecruitmentCloseException.conflict("RECRUITMENT_CLOSE_NOT_ALLOWED", "마감할 수 없는 모집 상태입니다.");
        }

        var snapshot = snapshot(schedule, true);
        if (!snapshot.version().equals(expected)) throw RecruitmentCloseException.targetsChanged();
        var closure = currentClosure(employerId, postingId, schedule);
        // 모든 잠금·명단 검사가 끝난 뒤 한 번 읽는다. 시작·종료 시각이나 정원으로 마감을 제한하지 않는다.
        var now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
        long notSelected = 0;
        if (schedule.getStatus() != WorkSchedule.Status.CLOSED) {
            closure = closures.saveAndFlush(new RecruitmentClosure(employerId, postingId, scheduleId, schedule.getStatus(),
                now, snapshot.confirmedCount(), snapshot.pendingCount()));
            if (closure.getId() == null || closure.getId() <= 0) throw RecruitmentCloseException.unavailable();
            for (var entry : snapshot.entries()) {
                if ("PENDING".equals(entry.workStatus())) {
                    entry.application().rejectForRecruitmentClose(closure.getId());
                    if (notifications != null) notifications.closed(entry.application().getId(), closure.getId());
                    notSelected++;
                }
            }
            schedule.closeRecruitment(closure.getId());
        }
        // 이미 CLOSED이면 현재 마감 연결만 읽고 새 이력·지원 변경은 만들지 않는다.
        var result = new RecruitmentCloseResponse(postingId, scheduleId, WorkSchedule.Status.CLOSED,
            closure == null ? null : closure.getId(),
            closure == null ? null : closure.getClosedAtUtc().atOffset(ZoneOffset.UTC).withOffsetSameInstant(DISPLAY_OFFSET),
            snapshot.confirmedCount(), notSelected);
        receipts.saveAndFlush(new RecruitmentCloseReceipt(employerId, key, postingId, scheduleId, result.closureId(),
            fingerprint, codec.encode(result), now));
        return result;
    }

    private RecruitmentCloseTargets.Snapshot snapshot(WorkSchedule schedule, boolean locking) {
        var apps = locking ? targets.findCurrentForUpdate(schedule.getId()) : targets.findCurrent(schedule.getId());
        var appIds = apps.stream().map(JobApplication::getId).toList();
        var assigned = appIds.isEmpty() ? List.<WorkAssignment>of()
            : locking ? targets.findAssignmentsForUpdate(appIds) : targets.findAssignments(appIds);
        var assignmentIds = assigned.stream().map(WorkAssignment::getId).toList();
        var changes = assignmentIds.isEmpty() ? List.<WorkChange>of()
            : locking ? targets.findChangesForUpdate(assignmentIds) : targets.findChanges(assignmentIds);
        return RecruitmentCloseTargets.snapshot(schedule.getJobPosting().getEmployer().getId(), schedule, apps, assigned, changes);
    }

    private RecruitmentClosure currentClosure(long employerId, long postingId, WorkSchedule schedule) {
        if (schedule.getStatus() != WorkSchedule.Status.CLOSED || schedule.getRecruitmentClosureId() == null) return null;
        var closure = closures.findById(schedule.getRecruitmentClosureId()).orElseThrow(RecruitmentCloseException::unavailable);
        if (closure.getEmployerId() != employerId || closure.getJobPostingId() != postingId
                || closure.getWorkScheduleId() != schedule.getId() || closure.getClosedAtUtc() == null
                || closure.getConfirmedCount() < 0 || closure.getNotSelectedCount() < 0) throw RecruitmentCloseException.unavailable();
        return closure;
    }

    private void requireEmployer(long employerId, long postingId, long scheduleId) {
        if (employerId <= 0 || postingId <= 0 || scheduleId <= 0) throw RecruitmentCloseException.invalid();
        members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
    }

    private static void validateStored(RecruitmentCloseReceipt receipt, RecruitmentCloseResponse response, long postingId, long scheduleId) {
        if (response == null || response.jobPostingId() != postingId || response.workScheduleId() != scheduleId
                || response.recruitmentStatus() != WorkSchedule.Status.CLOSED || response.confirmedCount() < 0
                || response.notSelectedCount() < 0 || !Objects.equals(receipt.getClosureId(), response.closureId())
                || (response.closureId() == null) != (response.closedAt() == null)
                || (response.closureId() != null && response.closureId() <= 0)
                || (response.closureId() == null && response.notSelectedCount() != 0)) {
            throw new IllegalStateException("Invalid recruitment closure receipt");
        }
    }
}
