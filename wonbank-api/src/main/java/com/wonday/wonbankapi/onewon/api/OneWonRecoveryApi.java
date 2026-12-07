package com.wonday.wonbankapi.onewon.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.onewon.dto.OneWonRecoveryRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonRecoveryResponse;
import com.wonday.wonbankapi.onewon.service.OneWonRecoveryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequiredArgsConstructor
public class OneWonRecoveryApi {
	private final OneWonRecoveryService service;

	@PostMapping(value = "/api/internal/one-won-verifications/{verificationRef}/resolve",
		consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<OneWonRecoveryResponse> recover(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@PathVariable String verificationRef, @Valid @RequestBody OneWonRecoveryRequest request) {
		if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
			.body(service.recover(principal.serviceCode(), verificationRef, request.externalMemberId()));
	}
}
