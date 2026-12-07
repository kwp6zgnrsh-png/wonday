package com.wonday.wonbankapi.salary.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResolutionResponse;
import com.wonday.wonbankapi.salary.service.SalaryPaymentResolutionService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequiredArgsConstructor
public class SalaryPaymentResolutionApi {

	private final SalaryPaymentResolutionService resolutions;

	@PostMapping(value = "/api/internal/salary-payments/resolve", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<SalaryPaymentResolutionResponse> resolve(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @RequestBody SalaryPaymentRequest request) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		SalaryPaymentResolutionResponse response = resolutions.resolve(principal.serviceCode(), request);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}
}