package com.wonday.farm.job.api;

import java.time.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.member.*;
import com.wonday.farm.reference.SearchRegionCatalog;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import com.wonday.farm.job.serialization.StrictIntegerDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

@RestController
@RequestMapping("/api/job-postings/{postingId}/search-region")
public class PostingRegionApi {
    private final JobPostingRepository postings;
    private final MemberRepository members;
    public PostingRegionApi(JobPostingRepository postings, MemberRepository members) { this.postings = postings; this.members = members; }
    public record Update(@NotNull @Min(0) @JsonDeserialize(using = StrictIntegerDeserializer.class) Integer expectedVersion,
        @NotBlank String provinceCode, @NotBlank String districtCode, @NotNull @AssertTrue Boolean confirmed) {}
    public record Region(long jobPostingId, String workLocation, String provinceCode, String districtCode,
        int version, OffsetDateTime confirmedAt, String source) {}
    private com.wonday.farm.job.entity.JobPosting owned(long member, long posting) {
        members.findById(member).filter(m -> m.memberRole().orElse(null) == MemberRole.EMPLOYER)
            .orElseThrow(() -> new AccessDeniedException("Employer role required"));
        return postings.findOwnedForUpdate(posting, member).orElseThrow(() -> new WorkerJobPostingException(
            HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND", "본인 공고를 찾을 수 없습니다.", null));
    }
    @GetMapping
    @Transactional
    public ResponseEntity<Region> get(@AuthenticationPrincipal FarmPrincipal employer, @PathVariable long postingId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response(owned(employer.memberId(), postingId)));
    }
    @PutMapping
    @Transactional
    public ResponseEntity<Region> put(@AuthenticationPrincipal FarmPrincipal employer, @PathVariable long postingId, @Valid @RequestBody Update request) {
        SearchRegionCatalog.require(request.provinceCode(), request.districtCode());
        var posting = owned(employer.memberId(), postingId);
        if (!java.util.Objects.equals(posting.getProvinceCode(), request.provinceCode()) ||
            !java.util.Objects.equals(posting.getDistrictCode(), request.districtCode())) {
            if (posting.getSearchRegionVersion() != request.expectedVersion())
                throw new WorkerJobPostingException(HttpStatus.CONFLICT, "SEARCH_REGION_VERSION_CONFLICT", "검색 지역이 변경됐어요. 최신 기록과 비교해 주세요.", "expectedVersion");
            if (posting.getSearchRegionVersion() == Integer.MAX_VALUE)
                throw new WorkerJobPostingException(HttpStatus.CONFLICT, "SEARCH_REGION_VERSION_EXHAUSTED", "검색 지역 버전을 더 변경할 수 없습니다.", null);
            posting.confirmSearchRegion(request.provinceCode(), request.districtCode(), LocalDateTime.now(ZoneOffset.UTC));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response(posting));
    }
    private static Region response(com.wonday.farm.job.entity.JobPosting p) {
        return new Region(p.getId(), p.getWorkLocation(), p.getProvinceCode(), p.getDistrictCode(), p.getSearchRegionVersion(),
            p.getSearchRegionConfirmedAt() == null ? null : p.getSearchRegionConfirmedAt().atOffset(ZoneOffset.UTC), p.getSearchRegionSource());
    }
}
