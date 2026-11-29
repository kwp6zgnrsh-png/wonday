package com.wonday.farm.demo.changereason;

import com.wonday.farm.auth.FarmPrincipal;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

// 확인 화면과 가상 데이터 준비만 제공한다. 조회·사유 저장은 정식 CHANGE-04 API를 호출한다.
@Profile("farm-demo")
@RestController
public class DemoWorkChangeReasonApi {
    private final DemoWorkChangeReasonFixtureService fixtures;

    public DemoWorkChangeReasonApi(DemoWorkChangeReasonFixtureService fixtures) { this.fixtures = fixtures; }

    @GetMapping(value = "/demo/work-change-reason", produces = "text/html;charset=UTF-8")
    public ResponseEntity<Resource> page() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new ClassPathResource("demo/farm-work-change-reason.html"));
    }

    @PostMapping(value = "/demo/api/work-change-reason/fixtures", produces = "application/json;charset=UTF-8")
    public ResponseEntity<DemoWorkChangeReasonFixtureService.FixtureResponse> prepare(
            @AuthenticationPrincipal FarmPrincipal employer) {
        if (employer == null) throw new AccessDeniedException("Employer session required");
        var result = fixtures.prepare(employer.memberId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
            .cacheControl(CacheControl.noStore()).body(result);
    }
}
