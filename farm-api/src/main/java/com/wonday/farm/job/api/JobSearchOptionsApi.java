package com.wonday.farm.job.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.*;
import com.wonday.farm.reference.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import java.util.List;

@RestController
public class JobSearchOptionsApi {
    private final MemberRepository members;
    private final AgriculturalCodeCatalog codes;
    public JobSearchOptionsApi(MemberRepository members, AgriculturalCodeCatalog codes) { this.members = members; this.codes = codes; }
    @GetMapping("/api/job-search/options")
    public ResponseEntity<Options> options(@AuthenticationPrincipal FarmPrincipal member) {
        members.findById(member.memberId()).filter(m -> m.memberRole().filter(r -> r == MemberRole.EMPLOYER || r == MemberRole.WORKER).isPresent())
            .orElseThrow(() -> new AccessDeniedException("Farm role required"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Options(codes.cropOptions(), SearchRegionCatalog.districts()));
    }
    public record Options(List<AgriculturalCodeCatalog.CodeOption> crops, List<SearchRegionCatalog.District> districts) {}
}
