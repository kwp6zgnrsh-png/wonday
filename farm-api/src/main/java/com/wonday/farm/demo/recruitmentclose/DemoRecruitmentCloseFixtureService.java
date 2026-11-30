package com.wonday.farm.demo.recruitmentclose;

import java.time.LocalDate;
import java.util.List;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 기존 가상 데이터 생성·소유자 검사를 재사용한다. 준비 자체는 일반 마감을 실행하지 않는다.
@Profile("farm-demo")
@Service
public class DemoRecruitmentCloseFixtureService {
    private static final List<String> TYPES = List.of("NORMAL", "TARGET_CHANGED", "EMPTY", "ALL_CANCELLED", "STARTED");
    private final DemoWorkCancellationAllFixtureService fixtures;

    public DemoRecruitmentCloseFixtureService(DemoWorkCancellationAllFixtureService fixtures) { this.fixtures = fixtures; }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public FixtureResponse prepare(long employerId) {
        var prepared = fixtures.prepare(employerId);
        if (prepared == null || prepared.jobPostingId() <= 0 || prepared.cases() == null || prepared.cases().size() != TYPES.size()
                || prepared.cases().stream().anyMatch(item -> item == null || !TYPES.contains(item.scenario())
                    || item.workScheduleId() <= 0 || item.workDate() == null)
                || prepared.cases().stream().map(DemoWorkCancellationAllFixtureService.FixtureCase::scenario).distinct().count() != TYPES.size()) {
            throw RecruitmentCloseException.unavailable();
        }
        var cases = prepared.cases().stream().map(item -> new FixtureCase(item.scenario(), label(item.scenario()),
            item.workScheduleId(), item.workDate(), item.recruitmentStatus())).toList();
        return new FixtureResponse(prepared.created(), prepared.jobPostingId(), cases);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DemoWorkCancellationAllFixtureService.MutationResponse changeRoster(long employerId, long postingId,
            long scheduleId, boolean select) {
        return fixtures.changeRoster(employerId, postingId, scheduleId, select);
    }

    private static String label(String scenario) {
        return switch (scenario) {
            case "NORMAL" -> "기본 마감 · 확정 2명 유지·대기 1명 미선정";
            case "TARGET_CHANGED" -> "명단 변경 409 · 대기자 추가·새 선정";
            case "EMPTY" -> "지원·확정 없음 · 0명 마감";
            case "ALL_CANCELLED" -> "전원 이미 취소 · 기존 취소 보존";
            case "STARTED" -> "시작 이후 마감 · 확정 1명 유지";
            default -> throw RecruitmentCloseException.unavailable();
        };
    }

    public record FixtureResponse(boolean created, long jobPostingId, List<FixtureCase> cases) {}
    public record FixtureCase(String scenario, String label, long workScheduleId, LocalDate workDate, String recruitmentStatus) {}
}
