package com.wonday.wonbankapi.payout.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResolutionResponse;
import com.wonday.wonbankapi.payout.service.ClaimPayoutResolutionService;
import com.wonday.wonbankapi.payout.service.ClaimPayoutService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/claim-payouts")
@RequiredArgsConstructor
public class ClaimPayoutApi {

	private final ClaimPayoutService service;
	private final ClaimPayoutResolutionService resolutions;

	@PostMapping(value = "/resolve", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<ClaimPayoutResolutionResponse> resolve(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @RequestBody ClaimPayoutRequest request) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		ClaimPayoutResolutionResponse response = resolutions.resolve(principal.serviceCode(), request);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> pay(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@RequestBody ClaimPayoutRequest request) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		if (principal.serviceCode() != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험금 지급을 요청할 수 있습니다.");
		}

		IdempotencyResponse response = service.pay(principal.serviceCode(), request);

		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}
}