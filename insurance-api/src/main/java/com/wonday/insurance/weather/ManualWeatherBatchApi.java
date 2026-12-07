package com.wonday.insurance.weather;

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
@RequestMapping("/api/admin/weather/batches")
@RequiredArgsConstructor
class ManualWeatherBatchApi {
    private final ManualWeatherBatchService batches;
    @PostMapping
    ResponseEntity<ManualWeatherBatchService.Progress> start(@AuthenticationPrincipal MemberPrincipal member,
            @Valid @RequestBody Request request) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore())
            .body(batches.start(member.memberId(), request.date(), Boolean.TRUE.equals(request.retryFailed()),Boolean.TRUE.equals(request.forceRefresh()),request.refreshKey()));
    }
    @GetMapping
    ResponseEntity<ManualWeatherBatchService.Progress> progress(@AuthenticationPrincipal MemberPrincipal member,
            @RequestParam LocalDate date) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(batches.progress(member.memberId(), date));
    }
    record Request(@NotNull LocalDate date, Boolean retryFailed, Boolean forceRefresh, String refreshKey) {}
}
