package com.wonday.wonbankapi.salary.api;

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
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.service.SalaryPaymentService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/salary-payments")
@RequiredArgsConstructor
public class SalaryPaymentApi {

	private final SalaryPaymentService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> pay(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@RequestBody SalaryPaymentRequest request) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		if (principal.serviceCode() != ServiceCode.FARM) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "농업 서버만 급여 지급을 요청할 수 있습니다.");
		}

		IdempotencyResponse response = service.pay(principal.serviceCode(), request);

		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}
}