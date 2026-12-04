package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/claims/intake-batches")
@RequiredArgsConstructor
class ManualCancellationBatchApi {
    private final ManualCancellationBatchService batches;
    @PostMapping
    ResponseEntity<ManualCancellationBatchService.Result> run(@AuthenticationPrincipal MemberPrincipal member,
            @Valid @RequestBody Request request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(batches.run(member.memberId(),request.date()));
    }
    record Request(@NotNull LocalDate date) {}
    @ExceptionHandler(com.wonday.insurance.platform.PlatformVerificationException.class)
    ResponseEntity<Failure> failed(com.wonday.insurance.platform.PlatformVerificationException failure) {
        return ResponseEntity.status(failure.getStatus()).cacheControl(CacheControl.noStore())
            .body(new Failure(failure.getCode(),failure.getMessage()));
    }
    record Failure(String code,String message) {}
}
