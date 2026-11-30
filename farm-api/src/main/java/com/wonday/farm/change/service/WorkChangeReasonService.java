package com.wonday.farm.change.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import com.wonday.farm.change.dto.WorkChangeReasonRequest;
import com.wonday.farm.change.dto.WorkChangeResultResponse;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.change.validation.CancellationInput;
import com.wonday.farm.change.validation.WorkChangeReasonInput;
import com.wonday.farm.insurance.entity.WorkChangeVersion;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.insurance.service.InsuranceTime;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkAssignmentRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WorkChangeReasonService {
    private final MemberRepository members;
    private final WorkAssignmentRepository assignments;
    private final WorkChangeRepository changes;
    private final ChangeStreamRepository streams;
    private final WorkChangeVersionRepository versions;
    private final Clock clock;

    public WorkChangeReasonService(MemberRepository members, WorkAssignmentRepository assignments,
            WorkChangeRepository changes, ChangeStreamRepository streams, WorkChangeVersionRepository versions,
            @Qualifier("insuranceChangeClock") Clock clock) {
        this.members = members;
        this.assignments = assignments;
        this.changes = changes;
        this.streams = streams;
        this.versions = versions;
        this.clock = clock;
    }

    // 여러 DB 조회가 같은 스냅샷에서 약정과 변경 결과를 읽도록 한다. 조회로 버전을 발행하지 않는다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public WorkChangeResultResponse find(long memberId, long assignmentId) {
        requireIds(memberId, assignmentId);
        var role = requireRole(memberId);
        var owner = assignments.findOwnership(assignmentId).orElseThrow(WorkChangeReasonException::assignmentNotFound);
        if ((role == MemberRole.EMPLOYER && owner.getEmployerId() != memberId)
                || (role == MemberRole.WORKER && owner.getWorkerId() != memberId)) {
            throw WorkChangeReasonException.assignmentNotFound();
        }
        var assignment = assignments.findById(assignmentId).orElseThrow(WorkChangeReasonException::assignmentNotFound);
        var change = changes.findByAssignmentId(assignmentId).orElseThrow(WorkChangeReasonException::changeNotFound);
        return response(assignment, change);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WorkChangeResultResponse update(long employerId, long assignmentId, WorkChangeReasonRequest request) {
        requireIds(employerId, assignmentId);
        var input = WorkChangeReasonInput.request(request);
        if (requireRole(employerId) != MemberRole.EMPLOYER) throw new AccessDeniedException("Employer role required");
        var owner = assignments.findOwnership(assignmentId).orElseThrow(WorkChangeReasonException::assignmentNotFound);
        if (owner.getEmployerId() != employerId) throw WorkChangeReasonException.assignmentNotFound();

        // 보험 폴링·최초 취소·조기 종료와 동일하게 근로자 스트림 → 근무 → 변경 행 순으로 잠근다.
        // 기록이 없으면 아래 404 예외로 트랜잭션을 롤백하며 변경을 새로 생성하지 않는다.
        streams.ensureExists(owner.getWorkerId());
        var stream = streams.lockWorker(owner.getWorkerId()).orElseThrow(WorkChangeReasonException::unavailable);
        var assignment = assignments.findByIdForUpdate(assignmentId).orElseThrow(WorkChangeReasonException::assignmentNotFound);
        var change = changes.findForUpdate(assignmentId).orElseThrow(WorkChangeReasonException::changeNotFound);

        // 같은 본문이어도 오래된 화면의 요청은 충돌이다. 내용 비교보다 먼저 검사한다.
        if (change.getSourceVersion() != input.expectedVersion()) throw WorkChangeReasonException.versionConflict();
        var current = response(assignment, change);
        if (change.getReasonCode() == input.reason() && change.getWeatherReasonCode() == input.weather()
                && Objects.equals(CancellationInput.normalizeDetail(change.getReasonDetail()), input.detail())) {
            // 실제 변경이 없으면 Clock·revise·버전 저장·발행 순번 증가를 수행하지 않는다.
            return current;
        }
        if (change.getSourceVersion() == Long.MAX_VALUE || stream.getLastSequence() == Long.MAX_VALUE) {
            throw WorkChangeReasonException.exhausted();
        }

        // 근무 시각·현재 시각·보험 처리 상태로 수정 기한을 제한하지 않는다.
        var now = LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
        change.revise(input.reason(), input.weather(), input.detail(), now);
        // revise는 사유·설명·updatedAt·sourceVersion만 갱신하며 이전 버전 행에는 손대지 않는다.
        versions.saveAndFlush(new WorkChangeVersion(owner.getWorkerId(), stream.nextSequence(),
            change, assignment.getAgreedTimeZone()));
        return response(assignment, change);
    }

    private MemberRole requireRole(long memberId) {
        return members.findById(memberId).flatMap(member -> member.memberRole())
            .orElseThrow(() -> new AccessDeniedException("Farm role required"));
    }

    private static void requireIds(long memberId, long assignmentId) {
        if (memberId <= 0 || assignmentId <= 0) throw WorkChangeReasonException.invalid();
    }

    private static WorkChangeResultResponse response(WorkAssignment assignment, WorkChange change) {
        if (change.getSourceVersion() <= 0
                || (assignment.getAgreedBreakStartAt() == null) != (assignment.getAgreedBreakEndAt() == null)) {
            throw WorkChangeReasonException.unavailable();
        }
        // 누락되거나 해석할 수 없는 과거 약정을 현재 공고의 값으로 보완하지 않는다.
        var zone = InsuranceTime.zone(assignment.getAgreedTimeZone());
        var start = InsuranceTime.local(assignment.getAgreedStartAt(), zone);
        var end = InsuranceTime.local(assignment.getAgreedEndAt(), zone);
        if (!end.isAfter(start)) throw WorkChangeReasonException.unavailable();
        return new WorkChangeResultResponse(change.getAssignmentId(), assignment.getAgreedTimeZone(), start, end,
            assignment.getAgreedBreakStartAt() == null ? null : InsuranceTime.local(assignment.getAgreedBreakStartAt(), zone),
            assignment.getAgreedBreakEndAt() == null ? null : InsuranceTime.local(assignment.getAgreedBreakEndAt(), zone),
            change.getId(), change.getChangeType(), change.getReasonCode(), change.getWeatherReasonCode(),
            change.getReasonDetail(), InsuranceTime.utc(change.getEffectiveAt(), zone),
            InsuranceTime.utc(change.getRecordedAt(), zone), InsuranceTime.utc(change.getUpdatedAt(), zone),
            Long.toString(change.getSourceVersion()));
    }
}
