package com.wonday.wonbankapi.transaction.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.transaction.dto.InternalTransactionResponse;
import com.wonday.wonbankapi.transaction.service.InternalTransactionQueryService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping(value = "/api/internal/transactions", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class InternalTransactionQueryApi {

	private final InternalTransactionQueryService service;

	@GetMapping("/premium-payments")
	public ResponseEntity<InternalTransactionResponse> findPremiumPayment(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @RequestParam("contractId") String contractId,
		@RequestParam("installmentNumber") String installmentNumber) {
		ServiceCode serviceCode = requireServiceCode(principal);

		long parsedContractId = parsePositiveDecimal(contractId, "보험 계약 ID");

		long parsedInstallmentNumber = parsePositiveDecimal(installmentNumber, "납부 회차");

		return response(service.findPremiumPayment(serviceCode, parsedContractId, parsedInstallmentNumber));
	}

	@GetMapping("/claim-payouts/{payoutId}")
	public ResponseEntity<InternalTransactionResponse> findClaimPayout(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @PathVariable("payoutId") String payoutId) {
		ServiceCode serviceCode = requireServiceCode(principal);

		long parsedPayoutId = parsePositiveDecimal(payoutId, "보험금 지급 건 ID");

		return response(service.findClaimPayout(serviceCode, parsedPayoutId));
	}

	@GetMapping("/salary-payments/{workAssignmentId}")
	public ResponseEntity<InternalTransactionResponse> findSalaryPayment(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@PathVariable("workAssignmentId") String workAssignmentId) {
		ServiceCode serviceCode = requireServiceCode(principal);

		long parsedWorkAssignmentId = parsePositiveDecimal(workAssignmentId, "근로배정 ID");

		return response(service.findSalaryPayment(serviceCode, parsedWorkAssignmentId));
	}

	private long parsePositiveDecimal(String value, String fieldName) {
		// 숫자로 변환하기 전에 원본 형식을 확인한다.
		// 공백 제거, 부호 처리, 16진수 변환을 허용하지 않는다.
		if (value == null || !value.matches("[0-9]{1,19}")) {
			throw invalidBusinessId(fieldName);
		}

		long parsed;

		try {
			parsed = Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidBusinessId(fieldName);
		}

		if (parsed <= 0) {
			throw invalidBusinessId(fieldName);
		}

		return parsed;
	}

	private ResponseStatusException invalidBusinessId(String fieldName) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST,
			fieldName + "는 공백·부호 없이 10진수 숫자로 입력해야 하며, " + "양수인 long 범위여야 합니다.");
	}

	private ServiceCode requireServiceCode(MemberLinkServicePrincipal principal) {
		if (principal == null || principal.serviceCode() == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		return principal.serviceCode();
	}

	private ResponseEntity<InternalTransactionResponse> response(InternalTransactionResponse body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}