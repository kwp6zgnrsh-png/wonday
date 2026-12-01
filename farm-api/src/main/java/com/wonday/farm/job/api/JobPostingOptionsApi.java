package com.wonday.farm.job.api;

import java.util.List;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

// 등록 화면은 표시 이름을 임의의 코드로 추정하지 않고 서버의 원본 선택지를 사용한다.
@RestController
public class JobPostingOptionsApi {
    private final AgriculturalCodeCatalog catalog;
    private final MemberRepository members;
    public JobPostingOptionsApi(AgriculturalCodeCatalog catalog, MemberRepository members) {
        this.catalog = catalog; this.members = members;
    }
    @GetMapping(value = "/api/job-postings/options", produces = "application/json;charset=UTF-8")
    public ResponseEntity<Options> options(@AuthenticationPrincipal FarmPrincipal employer) {
        members.findById(employer.memberId()).filter(m -> m.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(new Options(catalog.cropOptions(), catalog.workTypeOptions()));
    }
    public record Options(List<AgriculturalCodeCatalog.CodeOption> crops,
                          List<AgriculturalCodeCatalog.CodeOption> workTypes) {}
}
