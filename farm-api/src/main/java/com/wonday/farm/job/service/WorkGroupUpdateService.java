package com.wonday.farm.job.service;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import com.wonday.farm.job.dto.*;
import com.wonday.farm.job.entity.*;
import com.wonday.farm.job.exception.*;
import com.wonday.farm.job.repository.*;
import com.wonday.farm.job.validation.WorkGroupValidator;
import com.wonday.farm.member.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class WorkGroupUpdateService {
    private com.wonday.farm.notification.NotificationWriter notifications;
    @org.springframework.beans.factory.annotation.Autowired
    public void setNotifications(com.wonday.farm.notification.NotificationWriter notifications){this.notifications=notifications;}

    private final MemberRepository members;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final WorkScheduleRevisionRepository revisions;
    private final Clock clock;

    public WorkGroupUpdateService(MemberRepository members, JobPostingRepository postings,
            WorkScheduleRepository schedules, WorkScheduleRevisionRepository revisions,
            @Qualifier("jobClock") Clock clock) {
        this.members = members; this.postings = postings; this.schedules = schedules;
        this.revisions = revisions; this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UpdatedWorkGroupResponse update(long employerId, long postingId, UpdateWorkGroupRequest request) {
        members.findById(employerId)
            .filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        if (postingId <= 0) throw new JobPostingException("INVALID_REQUEST", "공고 ID는 양수여야 합니다.", "jobPostingId");
        if (request == null) throw new JobPostingException("INVALID_REQUEST", "요청을 입력해 주세요.", null);
        WorkGroupValidator.require(request.workGroupId());
        // 선정·지원·마감과 동일하게 공고부터 잠근다. 일정은 ID 오름차순으로 잠근다.
        var posting = postings.findOwnedForUpdate(postingId, employerId).orElseThrow(() ->
            new WorkScheduleUpdateException(HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND", "본인 공고를 찾을 수 없습니다.", null));
        var dates = schedules.findAllForWorkGroupUpdate(postingId);
        checkVersions(dates, request.expectedSchedules());
        if (Objects.equals(posting.getWorkGroupId(), request.workGroupId())) return response(posting, dates, Set.of());

        // 과거 회차의 취소된 약정은 자리를 점유하지 않는다. 약정 자체는 수정하지 않는다.
        for (var date : dates)
            if (schedules.countOccupyingAssignments(date.getId()) > 0)
                throw conflict("JOB_POSTING_ALREADY_CONFIRMED", "확정 근무가 남아 있는 공고의 작업군은 수정할 수 없습니다.");
        ZoneId zone;
        try { zone = ZoneId.of(posting.getTimeZone()); }
        catch (DateTimeException | NullPointerException exception) {
            throw conflict("TIME_ZONE_UNAVAILABLE", "공고의 시간대를 먼저 확인해 주세요.");
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var targets = dates.stream().filter(date -> date.getStatus() != WorkSchedule.Status.REMOVED).toList();
        if (targets.isEmpty()) throw conflict("WORK_GROUP_NOT_EDITABLE", "수정할 모집 일정이 없습니다.");
        for (var date : targets) {
            if (date.getPlannedStartAt() == null || !date.getPlannedStartAt().atZone(zone).toInstant().isAfter(now))
                throw conflict("WORK_ALREADY_STARTED", "시작한 날짜가 있는 공고의 작업군은 수정할 수 없습니다.");
            if (date.getTermsVersion() == Integer.MAX_VALUE)
                throw conflict("SCHEDULE_VERSION_EXHAUSTED", "조건 버전을 더 증가시킬 수 없습니다.");
        }
        var recordedAt = LocalDateTime.ofInstant(now, ZoneOffset.UTC);
        // 공통 값을 바꾸기 전에 모든 기준 이력을 보존한다. 취소 날짜의 과거 값도 소급 보완하지 않는다.
        for (var date : dates)
            if (!revisions.existsByWorkSchedule_IdAndTermsVersion(date.getId(), date.getTermsVersion()))
                revisions.save(WorkScheduleRevision.baseline(date, recordedAt));
        posting.updateWorkGroup(request.workGroupId());
        var changed = new HashSet<Long>();
        for (var date : targets) {
            date.updateConditions(new CreateJobPostingRequest.Schedule(date.getWorkDate(), date.getPlannedStartAt(),
                date.getPlannedEndAt(), date.getBreakStartAt(), date.getBreakEndAt()));
            revisions.save(WorkScheduleRevision.updated(date, employerId, recordedAt));
            changed.add(date.getId());
            if (notifications != null) notifications.changed(date.getId(), date.getTermsVersion());
        }
        // 지원 당시 버전과 재확인 이력은 변경하지 않아 기존 재확인·선정 검사가 새 버전을 요구한다.
        return response(posting, dates, changed);
    }

    private static void checkVersions(List<WorkSchedule> dates, List<UpdateWorkGroupRequest.ExpectedSchedule> expected) {
        if (expected == null || expected.isEmpty())
            throw new JobPostingException("INVALID_EXPECTED_SCHEDULES", "조회한 일정과 버전을 입력해 주세요.", "expectedSchedules");
        var versions = new HashMap<Long, Integer>();
        for (var item : expected) {
            if (item == null || item.workScheduleId() == null || item.workScheduleId() <= 0
                    || item.termsVersion() == null || item.termsVersion() <= 0
                    || versions.putIfAbsent(item.workScheduleId(), item.termsVersion()) != null)
                throw new JobPostingException("INVALID_EXPECTED_SCHEDULES", "일정 ID와 버전은 양수이며 중복될 수 없습니다.", "expectedSchedules");
        }
        if (versions.size() != dates.size() || dates.stream().anyMatch(date ->
                !Objects.equals(versions.get(date.getId()), date.getTermsVersion())))
            throw conflict("SCHEDULE_VERSION_CONFLICT", "일정 또는 조건이 변경되었습니다. 공고 전체를 다시 조회해 주세요.");
    }

    private static UpdatedWorkGroupResponse response(JobPosting posting, List<WorkSchedule> dates, Set<Long> changed) {
        return new UpdatedWorkGroupResponse(posting.getId(), posting.getWorkGroupId(), !changed.isEmpty(),
            dates.stream().map(date -> new UpdatedWorkGroupResponse.Schedule(date.getId(), date.getTermsVersion(),
                changed.contains(date.getId()))).toList());
    }
    private static WorkScheduleUpdateException conflict(String code, String message) {
        return new WorkScheduleUpdateException(HttpStatus.CONFLICT, code, message, null);
    }
}
