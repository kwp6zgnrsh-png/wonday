package com.wonday.insurance.weather;

import com.wonday.insurance.member.MemberPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/weather/collections/{id}/normalization")
@RequiredArgsConstructor
class WeatherObservationApi {
	private final WeatherObservationNormalizer normalizer;
	@GetMapping
	ResponseEntity<WeatherObservationNormalizer.Status> status(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long id) {
		return response(normalizer.status(member.memberId(), id));
	}
	@PostMapping
	ResponseEntity<WeatherObservationNormalizer.Status> retry(@AuthenticationPrincipal MemberPrincipal member, @PathVariable long id) {
		return response(normalizer.retry(member.memberId(), id));
	}
	private static ResponseEntity<WeatherObservationNormalizer.Status> response(WeatherObservationNormalizer.Status status) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status);
	}
}
