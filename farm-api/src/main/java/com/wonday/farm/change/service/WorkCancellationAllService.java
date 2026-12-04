package com.wonday.farm.change.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.dto.WorkCancellationAllPreviewResponse;
import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.dto.WorkCancellationAllResponse;
import com.wonday.farm.change.entity.WorkCancellationReceipt;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.repository.WorkCancellationReceiptRepository;
import com.wonday.farm.change.repository.WorkCancellationRequestLockRepository;
import com.wonday.farm.change.repository.WorkCancellationTargetsRepository;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.change.validation.WorkCancellationAllInput;
import com.wonday.farm.insurance.entity.ChangeStream;
import com.wonday.farm.insurance.entity.WorkChangeVersion;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.insurance.service.InsuranceTime;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkCancellationAllService {
    private com.wonday.farm.notification.NotificationWriter notifications;
    @org.springframework.beans.factory.annotation.Autowired
    public void setNotifications(com.wonday.farm.notification.NotificationWriter notifications){this.notifications=notifications;}

    private final MemberRepository members;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final WorkCancellationTargetsRepository targets;
    private final WorkCancellationRequestLockRepository requestLocks;
    private final WorkCancellationReceiptRepository receipts;
    private final ChangeStreamRepository streams;
    private final WorkChangeRepository changes;
    private final WorkChangeVersionRepository versions;
    private final WorkCancellationAllCodec codec;
    private final Clock clock;

    public WorkCancellationAllService(MemberRepository members, JobPostingRepository postings,
            WorkScheduleRepository schedules, WorkCancellationTargetsRepository targets,
            WorkCancellationRequestLockRepository requestLocks, WorkCancellationReceiptRepository receipts,
            ChangeStreamRepository streams, WorkChangeRepository changes, WorkChangeVersionRepository versions,
            WorkCancellationAllCodec codec, @Qualifier("insuranceChangeClock") Clock clock) {
        this.members = members; this.postings = postings; this.schedules = schedules; this.targets = targets;
        this.requestLocks = requestLocks; this.receipts = receipts; this.streams = streams;
        this.changes = changes; this.versions = versions; this.codec = codec; this.clock = clock;
    }

    // 읽기 스냅샷 안에서 명단을 확인한다. GET은 요청 잠금·스트림·성공 기록을 생성하지 않는다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkCancellationAllPreviewResponse preview(long employerId, long postingId, long scheduleId) {
        requireEmployer(employerId, postingId, scheduleId);
        var schedule = targets.findOwnedSchedule(employerId, postingId, scheduleId).orElseThrow(() ->
            WorkCancellationAllException.missing("WORK_SCHEDULE_NOT_FOUND", "본인 공고의 일정을 찾을 수 없습니다."));
        var apps = targets.findCurrent(scheduleId);
        var appIds = apps.stream().map(JobApplication::getId).toList();
        var assigned = appIds.isEmpty() ? List.<WorkAssignment>of() : targets.findAssignments(appIds);
        var assignmentIds = assigned.stream().map(WorkAssignment::getId).toList();
        var foundChanges = assignmentIds.isEmpty() ? List.<WorkChange>of() : targets.findChanges(assignmentIds);
        var snapshot = WorkCancellationAllTargets.snapshot(employerId, schedule, apps, assigned, foundChanges);
        return new WorkCancellationAllPreviewResponse(postingId, scheduleId, schedule.getWorkDate(), schedule.getStatus(),
            snapshot.version(), snapshot.confirmedCount(), snapshot.alreadyCancelledCount(), snapshot.pendingCount(),
            snapshot.entries().stream().map(WorkCancellationAllTargets.Entry::view).toList());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorkCancellationAllResponse cancel(long employerId, long postingId, long scheduleId,
            String requestKey, WorkCancellationAllRequest request) {
        var key = WorkCancellationAllInput.requestKey(requestKey);
        var input = WorkCancellationAllInput.request(request);
        String fingerprint = WorkCancellationAllInput.fingerprint(postingId, scheduleId, input);
        requireEmployer(employerId, postingId, scheduleId);

        // 고용주 요청 → 공고 → 일정 → 현재 지원 → 근로자 스트림 → 근무 → 변경 순서다.
        // 지원·선정은 같은 공고/일정 잠금을, 개인 변경·보험 조회는 같은 스트림 잠금을 사용한다.
        requestLocks.ensureExists(employerId);
        requestLocks.lockEmployer(employerId).orElseThrow(WorkCancellationAllException::unavailable);
        postings.findOwnedForUpdate(postingId, employerId).orElseThrow(() ->
            WorkCancellationAllException.missing("JOB_POSTING_NOT_FOUND", "본인 공고를 찾을 수 없습니다."));
        var schedule = schedules.findByIdAndJobPosting_Id(scheduleId, postingId).orElseThrow(() ->
            WorkCancellationAllException.missing("WORK_SCHEDULE_NOT_FOUND", "해당 공고의 일정을 찾을 수 없습니다."));

        var previous = receipts.findByEmployerIdAndRequestKey(employerId, key);
        if (previous.isPresent()) {
            var receipt = previous.get();
            if (receipt.getJobPostingId() != postingId || receipt.getWorkScheduleId() != scheduleId
                    || !fingerprint.equals(receipt.getRequestFingerprint())) {
                throw conflict("IDEMPOTENCY_KEY_CONFLICT", "성공한 요청 키에 다른 내용을 보낼 수 없습니다. 새 요청 키를 사용해 주세요.");
            }
            var stored = codec.decode(receipt.getResponsePayload());
            if (stored == null || stored.jobPostingId() != postingId || stored.workScheduleId() != scheduleId
                    || stored.recruitmentStatus() != WorkSchedule.Status.CLOSED || stored.items() == null
                    || stored.newlyCancelledCount() < 0 || stored.alreadyCancelledCount() < 0
                    || stored.notSelectedCount() < 0 || stored.items().size() != stored.newlyCancelledCount()) {
                throw new IllegalStateException("Invalid cancellation receipt");
            }
            // 현재 명단·상태·시간으로 다시 판단하지 않는다. 사유 보완 후에도 최초 응답 그대로다.
            return stored;
        }
        if (schedule.getStatus() == WorkSchedule.Status.REMOVED) {
            throw conflict("RECRUITMENT_CANCELLED", "모집 취소된 일정에는 새 날짜 전체 취소를 요청할 수 없습니다.");
        }
        if (!Set.of(WorkSchedule.Status.OPEN, WorkSchedule.Status.PAUSED, WorkSchedule.Status.CLOSED).contains(schedule.getStatus())) {
            throw conflict("SCHEDULE_NOT_CANCELLABLE", "날짜 전체 취소를 처리할 수 없는 모집 상태입니다.");
        }

        var apps = targets.findCurrentForUpdate(scheduleId);
        var appIds = apps.stream().map(JobApplication::getId).toList();
        var references = appIds.isEmpty() ? List.<WorkCancellationTargetsRepository.AssignmentReference>of()
            : targets.findAssignmentReferences(appIds);
        Map<Long, JobApplication> appById = apps.stream().collect(Collectors.toMap(JobApplication::getId, app -> app));
        var assignedWorkers = references.stream().map(ref -> {
            var app = appById.get(ref.getApplicationId());
            if (app == null) throw WorkCancellationAllException.unavailable();
            return app.getWorkerId();
        }).distinct().sorted().toList();
        Map<Long, ChangeStream> lockedStreams = new HashMap<>();
        // 모든 스트림을 오름차순으로 확보한 뒤에만 근무 잠금을 시작한다.
        for (long workerId : assignedWorkers) {
            streams.ensureExists(workerId);
            lockedStreams.put(workerId, streams.lockWorker(workerId).orElseThrow(WorkCancellationAllException::unavailable));
        }
        var assigned = appIds.isEmpty() ? List.<WorkAssignment>of() : targets.findAssignmentsForUpdate(appIds);
        var assignmentIds = assigned.stream().map(WorkAssignment::getId).toList();
        var referenceIds = references.stream().map(WorkCancellationTargetsRepository.AssignmentReference::getAssignmentId)
            .collect(Collectors.toSet());
        if (assigned.size() != references.size() || !referenceIds.equals(Set.copyOf(assignmentIds))) {
            throw conflict("WORK_STATE_CONFLICT", "확정 근무가 변경되었습니다. 최신 명단을 확인해 주세요.");
        }
        var foundChanges = assignmentIds.isEmpty() ? List.<WorkChange>of() : targets.findChangesForUpdate(assignmentIds);
        var snapshot = WorkCancellationAllTargets.snapshot(employerId, schedule, apps, assigned, foundChanges);
        if (!snapshot.version().equals(input.expectedTargetsVersion())) throw WorkCancellationAllException.targetsChanged();
        for (var entry : snapshot.entries()) {
            if ("EARLY_ENDED".equals(entry.workStatus()) || "COMPLETED".equals(entry.workStatus())) {
                throw conflict("WORK_ALREADY_FINISHED", "조기 종료·완료된 근무가 있어 날짜 전체를 시작 전 취소할 수 없습니다.");
            }
        }

        // 모든 잠금 확보 후 한 번 읽는다. 시작 비교 전에는 마이크로초로 잘라내지 않는다.
        Instant instant = clock.instant();
        var plans = snapshot.entries().stream().filter(entry -> "CONFIRMED".equals(entry.workStatus()))
            .sorted(java.util.Comparator.comparing(entry -> entry.assignment().getId())).toList();
        for (var plan : plans) {
            var assignment = plan.assignment();
            var start = InsuranceTime.local(assignment.getAgreedStartAt(), InsuranceTime.zone(assignment.getAgreedTimeZone())).toInstant();
            if (!instant.isBefore(start)) throw conflict("WORK_ALREADY_STARTED", "시작한 근무가 있어 날짜 전체를 시작 전 취소할 수 없습니다.");
        }
        var counts = plans.stream().collect(Collectors.groupingBy(entry -> entry.application().getWorkerId(), Collectors.counting()));
        for (var item : counts.entrySet()) {
            var stream = lockedStreams.get(item.getKey());
            if (stream == null) throw WorkCancellationAllException.unavailable();
            if (stream.getLastSequence() > Long.MAX_VALUE - item.getValue()) {
                throw conflict("WORK_CHANGE_SEQUENCE_EXHAUSTED", "변경 발행 순번을 더 증가시킬 수 없습니다.");
            }
        }

        var now = LocalDateTime.ofInstant(instant.truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
        schedule.closeForWorkCancellation();
        long notSelected = 0;
        for (var entry : snapshot.entries()) {
            if ("PENDING".equals(entry.workStatus())) {
                entry.application().rejectForWorkCancellation();
                if (notifications != null) notifications.cancelledPending(entry.application().getId(), "all:"+scheduleId);
                notSelected++;
            }
        }
        var resultItems = new ArrayList<WorkCancellationAllResponse.Item>();
        var newVersions = new ArrayList<WorkChangeVersion>();
        for (var plan : plans) {
            var assignment = plan.assignment();
            var change = changes.saveAndFlush(new WorkChange(assignment.getId(), employerId, WorkChange.Type.CANCELLED,
                input.reason(), input.weather(), input.detail(), now, now));
            if (notifications != null) notifications.assignmentChanged(assignment.getId(), change.getId(), false);
            var stream = lockedStreams.get(plan.application().getWorkerId());
            newVersions.add(new WorkChangeVersion(plan.application().getWorkerId(), stream.nextSequence(),
                change, assignment.getAgreedTimeZone()));
            var zone = InsuranceTime.zone(assignment.getAgreedTimeZone());
            var at = InsuranceTime.utc(now, zone);
            resultItems.add(new WorkCancellationAllResponse.Item(assignment.getId(), change.getId(),
                change.getChangeType(), Long.toString(change.getSourceVersion()), at, at, at));
        }
        if (!newVersions.isEmpty()) versions.saveAllAndFlush(newVersions);
        var result = new WorkCancellationAllResponse(postingId, scheduleId, schedule.getStatus(),
            resultItems.size(), snapshot.alreadyCancelledCount(), notSelected, List.copyOf(resultItems));
        receipts.saveAndFlush(new WorkCancellationReceipt(employerId, key, postingId, scheduleId,
            fingerprint, codec.encode(result), now));
        return result;
    }

    private void requireEmployer(long employerId, long postingId, long scheduleId) {
        if (employerId <= 0 || postingId <= 0 || scheduleId <= 0) throw WorkCancellationAllException.invalid();
        members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
    }

    private static WorkCancellationAllException conflict(String code, String message) {
        return WorkCancellationAllException.conflict(code, message);
    }
}
