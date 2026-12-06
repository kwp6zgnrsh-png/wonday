package com.wonday.farm.job.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class JobPostingQueryService {
    private final MemberRepository members;
    private final JobPostingRepository postings;
    private final WorkScheduleRepository schedules;
    private final AgriculturalCodeCatalog codes;
    private final Clock clock;

    @Autowired
    public JobPostingQueryService(MemberRepository members, JobPostingRepository postings, WorkScheduleRepository schedules,
            AgriculturalCodeCatalog codes, @Qualifier("jobClock") Clock clock) {
        this.members = members; this.postings = postings; this.schedules = schedules; this.codes = codes; this.clock = clock;
    }
    // 기존 호출부의 생성자 호환을 유지한다. Spring은 위의 명시적 의존성을 사용한다.
    public JobPostingQueryService(MemberRepository members, JobPostingRepository postings, WorkScheduleRepository schedules) {
        this(members, postings, schedules, new AgriculturalCodeCatalog(), Clock.systemUTC());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public MyJobPostingsResponse findMine(long employerId) {
        members.findById(employerId).filter(member -> member.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        Instant now = clock.instant();
        var asOf = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        var owned = postings.findByEmployer_IdOrderByIdDesc(employerId);
        if (owned.isEmpty()) return new MyJobPostingsResponse(List.of(), new MyJobPostingsResponse.Summary(0, 0, 0, 0), asOf);

        var countsBySchedule = schedules.countOwnedSchedules(employerId).stream()
            .collect(Collectors.toMap(WorkScheduleRepository.ScheduleCounts::getWorkScheduleId, Function.identity()));
        var pendingBySchedule = schedules.countOwnedScheduleApplicants(employerId).stream()
            .collect(Collectors.toMap(WorkScheduleRepository.ScheduleApplicantCounts::getWorkScheduleId, Function.identity()));
        var countsByPosting = schedules.countOwnedPostingApplicants(employerId).stream()
            .collect(Collectors.toMap(WorkScheduleRepository.PostingApplicantCounts::getJobPostingId, Function.identity()));
        var totals = schedules.countOwnedApplicants(employerId);
        Map<Long, List<MyJobPostingsResponse.Schedule>> dates = new HashMap<>();
        for (var schedule : schedules.findOwnedSchedules(employerId)) {
            var posting = schedule.getJobPosting();
            var count = countsBySchedule.get(schedule.getId());
            var pending = pendingBySchedule.get(schedule.getId());
            long applicants = count == null ? 0 : count.getApplicantCount();
            long confirmed = count == null ? 0 : count.getConfirmedCount();
            var row = new MyJobPostingsResponse.Schedule(schedule.getId(), schedule.getWorkDate(), schedule.getPlannedStartAt(),
                schedule.getPlannedEndAt(), schedule.getBreakStartAt(), schedule.getBreakEndAt(), schedule.getStatus(),
                schedule.getTermsVersion(), applicants, confirmed, Math.max((long) posting.getHeadcount() - confirmed, 0),
                pending == null ? 0 : pending.getPendingCount(), recruiting(schedule, now));
            dates.computeIfAbsent(posting.getId(), id -> new ArrayList<>()).add(row);
        }
        var items = owned.stream().map(posting -> {
            var rows = dates.getOrDefault(posting.getId(), List.of());
            var counts = countsByPosting.get(posting.getId());
            return new MyJobPostingsResponse.Posting(posting.getId(), posting.getTitle(), posting.getDescription(),
                posting.getCropCode(), posting.getWorkTypeCode(), posting.getWorkLocation(), posting.getTimeZone(),
                posting.getHeadcount(), posting.getDailyWage(), rows, posting.getLatitude(), posting.getLongitude(), posting.getWorkGroupId(),
                codes.cropName(posting.getCropCode()), codes.workTypeName(posting.getWorkTypeCode()),
                counts == null ? 0 : counts.getApplicantCount(), counts == null ? 0 : counts.getPendingCount(),
                rows.stream().anyMatch(MyJobPostingsResponse.Schedule::recruiting), posting.getProvinceCode(), posting.getDistrictCode());
        }).toList();
        return new MyJobPostingsResponse(items, new MyJobPostingsResponse.Summary(items.size(),
            items.stream().filter(MyJobPostingsResponse.Posting::recruiting).count(),
            totals == null ? 0 : totals.getApplicantCount(), totals == null ? 0 : totals.getPendingCount()), asOf);
    }

    private static boolean recruiting(WorkSchedule schedule, Instant now) {
        if (schedule.getStatus() != WorkSchedule.Status.OPEN || schedule.getPlannedStartAt() == null) return false;
        String value = schedule.getJobPosting().getTimeZone();
        if (value == null || value.isBlank()) return false;
        try {
            var offsets = ZoneId.of(value).getRules().getValidOffsets(schedule.getPlannedStartAt());
            return offsets.size() == 1 && now.isBefore(schedule.getPlannedStartAt().toInstant(offsets.getFirst()));
        } catch (DateTimeException exception) { return false; }
    }
}
