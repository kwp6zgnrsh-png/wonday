package com.wonday.farm.work.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.exception.WorkApplicantException;
import com.wonday.farm.work.service.WorkApplicantResumeService;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value="/api/job-postings/{jobPostingId}/schedules/{workScheduleId}/applications/{applicationId}/resume", produces="application/json;charset=UTF-8")
public class WorkApplicantResumeApi {
    private final WorkApplicantResumeService service;
    public WorkApplicantResumeApi(WorkApplicantResumeService service) { this.service = service; }
    @GetMapping
    public ResponseEntity<WorkApplicantResumeService.View> get(@AuthenticationPrincipal FarmPrincipal employer,
            @PathVariable String jobPostingId, @PathVariable String workScheduleId, @PathVariable String applicationId) {
        if (employer == null || employer.role() != MemberRole.EMPLOYER) throw new AccessDeniedException("Employer session required");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.get(
            employer.memberId(), id(jobPostingId), id(workScheduleId), id(applicationId)));
    }
    private static long id(String value) {
        try { if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw WorkApplicantException.invalid();
            return Long.parseLong(value);
        } catch (NumberFormatException error) { throw WorkApplicantException.invalid(); }
    }
}
