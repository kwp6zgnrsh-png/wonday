package com.wonday.farm.change.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.dto.WorkCancellationAllPreviewResponse;
import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.dto.WorkCancellationAllResponse;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.service.WorkCancellationAllService;
import com.wonday.farm.change.validation.WorkCancellationAllInput;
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
@RequestMapping(value = "/api/job-postings/{jobPostingId}/schedules/{workScheduleId}/work-cancellations",
    produces = "application/json;charset=UTF-8")
public class WorkCancellationAllApi {
    private final WorkCancellationAllService service;
    public WorkCancellationAllApi(WorkCancellationAllService service) { this.service = service; }

    @GetMapping("/preview")
    public ResponseEntity<WorkCancellationAllPreviewResponse> preview(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable("jobPostingId") String postingId, @PathVariable("workScheduleId") String scheduleId) {
        if (employer == null) throw new AccessDeniedException("Employer session required");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(employer.memberId(),
            WorkCancellationAllInput.id(postingId), WorkCancellationAllInput.id(scheduleId)));
    }

    // 매핑에 consumes를 두지 않아 415도 이 API 전용 JSON 오류로 응답한다.
    @PostMapping
    public ResponseEntity<WorkCancellationAllResponse> cancel(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable("jobPostingId") String postingId, @PathVariable("workScheduleId") String scheduleId,
            @RequestHeader HttpHeaders headers, @RequestBody WorkCancellationAllRequest request) {
        if (employer == null) throw new AccessDeniedException("Employer session required");
        var keys = headers.get("Idempotency-Key");
        if (keys == null || keys.size() != 1) throw WorkCancellationAllException.invalid();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.cancel(employer.memberId(),
            WorkCancellationAllInput.id(postingId), WorkCancellationAllInput.id(scheduleId), keys.getFirst(), request));
    }
}
