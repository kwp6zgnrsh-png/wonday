package com.wonday.wonbankapi.accountgrant.api;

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

import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationResponse;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantVerificationService;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/account-grants")
@RequiredArgsConstructor
public class AccountGrantVerificationApi {

	private final AccountGrantVerificationService verificationService;

	@PostMapping(value = "/verify", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<AccountGrantVerificationResponse> verify(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@Valid @RequestBody AccountGrantVerificationRequest request) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		AccountGrantVerificationResponse response = verificationService.verify(principal.serviceCode(), request);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}
}