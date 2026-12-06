package com.wonday.wonbankapi.accountgrant.api;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationResponse;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantVerificationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/account-grants")
@RequiredArgsConstructor
public class AccountGrantVerificationApi {

	private final AccountGrantVerificationService verificationService;

	@PostMapping("/verify")
	public ResponseEntity<AccountGrantVerificationResponse> verify(
		@Valid @RequestBody AccountGrantVerificationRequest request) {
		AccountGrantVerificationResponse response = verificationService.verify(request);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}
}