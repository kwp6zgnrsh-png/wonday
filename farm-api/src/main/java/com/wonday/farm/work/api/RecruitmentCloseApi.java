package com.wonday.farm.work.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.work.dto.RecruitmentClosePreviewResponse;
import com.wonday.farm.work.dto.RecruitmentCloseRequest;
import com.wonday.farm.work.dto.RecruitmentCloseResponse;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.service.RecruitmentCloseService;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/job-postings/{jobPostingId}/schedules/{workScheduleId}/recruitment-close",
    produces = "application/json;charset=UTF-8")
public class RecruitmentCloseApi {
    private final RecruitmentCloseService service;
    public RecruitmentCloseApi(RecruitmentCloseService service) { this.service = service; }

    @GetMapping("/preview")
    public ResponseEntity<RecruitmentClosePreviewResponse> preview(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable("jobPostingId") String postingId, @PathVariable("workScheduleId") String scheduleId) {
        if (employer == null) throw new AccessDeniedException("Employer session required");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(employer.memberId(),
            RecruitmentCloseInput.id(postingId), RecruitmentCloseInput.id(scheduleId)));
    }

    // consumes는 지정하지 않아 지원하지 않는 본문 형식도 전용 415 JSON 오류로 응답한다.
    @PostMapping
    public ResponseEntity<RecruitmentCloseResponse> close(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable("jobPostingId") String postingId, @PathVariable("workScheduleId") String scheduleId,
            @RequestHeader HttpHeaders headers, @RequestBody RecruitmentCloseRequest request) {
        if (employer == null) throw new AccessDeniedException("Employer session required");
        var keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw RecruitmentCloseException.invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.close(employer.memberId(),
            RecruitmentCloseInput.id(postingId), RecruitmentCloseInput.id(scheduleId), keys.getFirst(), request));
    }
}
