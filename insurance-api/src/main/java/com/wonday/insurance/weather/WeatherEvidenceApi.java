package com.wonday.insurance.weather;

import com.wonday.insurance.member.MemberPrincipal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
class WeatherEvidenceApi {
    private final WeatherEvidenceService evidence;
    @GetMapping("/api/admin/weather/batches/history")
    ResponseEntity<WeatherEvidenceService.History> history(@AuthenticationPrincipal MemberPrincipal member, @RequestParam LocalDate date) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(evidence.history(member.memberId(), date));
    }
    @GetMapping("/api/admin/weather/collections/{id}/observations")
    ResponseEntity<WeatherEvidenceService.Observations> observations(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(evidence.observations(member.memberId(), id));
    }
}
