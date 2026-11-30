package com.wonday.farm.demo.cancelall;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.validation.WorkCancellationAllInput;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

// 가상 데이터 준비·명단 변화만 보조한다. 전체 취소·재요청은 정식 CHANGE-05 API를 사용한다.
@Profile("farm-demo")
@RestController
public class DemoWorkCancellationAllApi {
    private final DemoWorkCancellationAllFixtureService fixtures;
    public DemoWorkCancellationAllApi(DemoWorkCancellationAllFixtureService fixtures) { this.fixtures = fixtures; }

    @GetMapping(value = "/demo/work-cancel-all", produces = "text/html;charset=UTF-8")
    public ResponseEntity<Resource> page() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new ClassPathResource("demo/farm-work-cancel-all.html"));
    }

    @PostMapping(value = "/demo/api/work-cancel-all/fixtures", produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkCancellationAllFixtureService.FixtureResponse> prepare(
            @AuthenticationPrincipal FarmPrincipal employer) {
        long memberId = memberId(employer);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(fixtures.prepare(memberId));
    }

    @PostMapping(value = "/demo/api/work-cancel-all/fixtures/{jobPostingId}/schedules/{workScheduleId}/pending",
        produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> pending(
            @AuthenticationPrincipal FarmPrincipal employer, @PathVariable("jobPostingId") String postingId,
            @PathVariable("workScheduleId") String scheduleId) {
        return mutate(employer, postingId, scheduleId, false);
    }

    @PostMapping(value = "/demo/api/work-cancel-all/fixtures/{jobPostingId}/schedules/{workScheduleId}/selection",
        produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> select(
            @AuthenticationPrincipal FarmPrincipal employer, @PathVariable("jobPostingId") String postingId,
            @PathVariable("workScheduleId") String scheduleId) {
        return mutate(employer, postingId, scheduleId, true);
    }

    private ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> mutate(
            FarmPrincipal employer, String postingId, String scheduleId, boolean select) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fixtures.changeRoster(memberId(employer),
            WorkCancellationAllInput.id(postingId), WorkCancellationAllInput.id(scheduleId), select));
    }

    private static long memberId(FarmPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Employer session required");
        return principal.memberId();
    }
}
