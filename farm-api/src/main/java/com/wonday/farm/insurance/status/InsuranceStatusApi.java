package com.wonday.farm.insurance.status;
import com.wonday.farm.auth.FarmPrincipal;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping(value = "/api/me/insurance-status", produces = "application/json;charset=UTF-8")
public class InsuranceStatusApi {
    private final InsuranceStatusService service;
    public InsuranceStatusApi(InsuranceStatusService service) { this.service = service; }
    @GetMapping
    public ResponseEntity<?> status(@AuthenticationPrincipal FarmPrincipal member) {
        if (member == null) return ResponseEntity.status(401).cacheControl(CacheControl.noStore())
            .body(new ApiError("AUTHENTICATION_REQUIRED", "로그인이 필요합니다."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Status(service.findMine(member.memberId())));
    }
    @ExceptionHandler({InsuranceStatusException.class, DataAccessException.class, TransactionException.class})
    ResponseEntity<ApiError> unavailable() {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
            .body(new ApiError("INSURANCE_STATUS_UNAVAILABLE", "보험 가입 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> forbidden() {
        return ResponseEntity.status(403).cacheControl(CacheControl.noStore())
            .body(new ApiError("WORKER_ROLE_REQUIRED", "근로자 본인만 보험 가입 상태를 조회할 수 있습니다."));
    }
    public record Status(InsuranceEnrollmentStatus status) {}
    public record ApiError(String code, String message) {}
}
