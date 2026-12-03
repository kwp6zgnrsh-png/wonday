package com.wonday.wonbankapi.funding.api;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.service.SimulationFundingService;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/simulation-fundings")
@RequiredArgsConstructor
public class SimulationFundingApi {

	private final SimulationFundingService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> fund(@AuthenticationPrincipal CustomerPrincipal principal,
		@RequestBody SimulationFundingRequest request) {
		Long administratorId = principal == null ? null : principal.getCustomerId();

		IdempotencyResponse response = service.fund(administratorId, request);

		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}
}