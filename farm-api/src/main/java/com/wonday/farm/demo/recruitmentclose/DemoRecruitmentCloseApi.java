package com.wonday.farm.demo.recruitmentclose;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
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

// 실제 마감·재요청은 정식 WORK-05 API로 처리하며, 이 컨트롤러는 시연·조회만 보조한다.
@Profile("farm-demo")
@RestController
public class DemoRecruitmentCloseApi {
    private final DemoRecruitmentCloseFixtureService fixtures;
    private final DemoRecruitmentCloseQueryService queries;
    public DemoRecruitmentCloseApi(DemoRecruitmentCloseFixtureService fixtures, DemoRecruitmentCloseQueryService queries) {
        this.fixtures = fixtures; this.queries = queries;
    }

    @GetMapping(value = "/demo/recruitment-close", produces = "text/html;charset=UTF-8")
    public ResponseEntity<Resource> page() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ClassPathResource("demo/farm-recruitment-close.html"));
    }
    @PostMapping(value = "/demo/api/recruitment-close/fixtures", produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoRecruitmentCloseFixtureService.FixtureResponse> prepare(@AuthenticationPrincipal FarmPrincipal employer) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(fixtures.prepare(memberId(employer)));
    }
    @PostMapping(value = "/demo/api/recruitment-close/fixtures/{jobPostingId}/schedules/{workScheduleId}/pending",
        produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> pending(
            @AuthenticationPrincipal FarmPrincipal employer, @PathVariable("jobPostingId") String postingId,
            @PathVariable("workScheduleId") String scheduleId) {
        return mutate(employer, postingId, scheduleId, false);
    }
    @PostMapping(value = "/demo/api/recruitment-close/fixtures/{jobPostingId}/schedules/{workScheduleId}/selection",
        produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> select(
            @AuthenticationPrincipal FarmPrincipal employer, @PathVariable("jobPostingId") String postingId,
            @PathVariable("workScheduleId") String scheduleId) {
        return mutate(employer, postingId, scheduleId, true);
    }
    @GetMapping(value = "/demo/api/recruitment-close/postings/{jobPostingId}/schedules/{workScheduleId}/history",
        produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoRecruitmentCloseQueryService.HistoryResponse> history(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable("jobPostingId") String postingId, @PathVariable("workScheduleId") String scheduleId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.find(memberId(employer),
            RecruitmentCloseInput.id(postingId), RecruitmentCloseInput.id(scheduleId)));
    }
    private ResponseEntity<DemoWorkCancellationAllFixtureService.MutationResponse> mutate(FarmPrincipal employer,
            String postingId, String scheduleId, boolean select) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(fixtures.changeRoster(memberId(employer),
            RecruitmentCloseInput.id(postingId), RecruitmentCloseInput.id(scheduleId), select));
    }
    private static long memberId(FarmPrincipal principal) {
        if (principal == null) throw new AccessDeniedException("Employer session required");
        return principal.memberId();
    }
}
