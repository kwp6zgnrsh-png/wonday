package com.wonday.farm.job.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.*;
import com.wonday.farm.job.service.WorkGroupUpdateService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value = "/api/job-postings/{jobPostingId}/work-group", produces = "application/json;charset=UTF-8")
public class WorkGroupUpdateApi {
    private final WorkGroupUpdateService service;
    public WorkGroupUpdateApi(WorkGroupUpdateService service) { this.service = service; }
    @PutMapping
    public ResponseEntity<UpdatedWorkGroupResponse> update(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable long jobPostingId, @Valid @RequestBody UpdateWorkGroupRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.update(employer.memberId(), jobPostingId, request));
    }
}
