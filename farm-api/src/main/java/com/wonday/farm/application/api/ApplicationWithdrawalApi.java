package com.wonday.farm.application.api;

import com.wonday.farm.application.dto.ApplicationWithdrawalResponse;
import com.wonday.farm.application.exception.ApplicationException;
import com.wonday.farm.application.service.ApplicationWithdrawalService;
import com.wonday.farm.auth.FarmPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value="/api/me/applications/{applicationId}/withdrawal", produces="application/json;charset=UTF-8")
public class ApplicationWithdrawalApi {
    private final ApplicationWithdrawalService service;
    public ApplicationWithdrawalApi(ApplicationWithdrawalService service) { this.service=service; }
    @GetMapping
    public ResponseEntity<ApplicationWithdrawalResponse.Preview> preview(@AuthenticationPrincipal FarmPrincipal worker,@PathVariable String applicationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.preview(workerId(worker),id(applicationId)));
    }
    @PostMapping
    public ResponseEntity<ApplicationWithdrawalResponse> withdraw(@AuthenticationPrincipal FarmPrincipal worker,@PathVariable String applicationId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.withdraw(workerId(worker),id(applicationId)));
    }
    private static long workerId(FarmPrincipal worker) {
        if(worker==null) throw new AccessDeniedException("Worker session required");
        return worker.memberId();
    }
    private static long id(String value) {
        try {
            if(value==null||!value.matches("[1-9][0-9]{0,18}")) throw ApplicationException.invalidRequest();
            return Long.parseLong(value);
        } catch(NumberFormatException ex) { throw ApplicationException.invalidRequest(); }
    }
}
