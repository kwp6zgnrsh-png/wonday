package com.wonday.wonbankapi.accountverification.api;

import java.util.Enumeration;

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

import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.accountverification.service.AccountVerificationService;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/account-verifications")
@RequiredArgsConstructor
public class AccountVerificationApi {

	private final AccountVerificationService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> verify(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@Valid @RequestBody AccountVerificationRequest request, HttpServletRequest httpRequest) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		String requestKey = readRequestKey(httpRequest);

		IdempotencyResponse response = service.verify(principal.serviceCode(), requestKey, request);

		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}

	private String readRequestKey(HttpServletRequest request) {
		Enumeration<String> values = request.getHeaders("Idempotency-Key");

		if (!values.hasMoreElements()) {
			throw invalidRequestKey();
		}

		String requestKey = values.nextElement();

		if (values.hasMoreElements() || requestKey == null || !requestKey.matches("[\\x21-\\x7E]{1,100}")) {
			throw invalidRequestKey();
		}

		return requestKey;
	}

	private ResponseStatusException invalidRequestKey() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST,
			"Idempotency-Key 헤더는 하나만 전달해야 하며, " + "공백 없는 ASCII 문자 1~100자여야 합니다.");
	}
}