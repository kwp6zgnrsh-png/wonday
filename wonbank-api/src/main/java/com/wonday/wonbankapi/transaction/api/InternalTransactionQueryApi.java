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
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @RequestParam("contractId") long contractId,
		@RequestParam("installmentNumber") long installmentNumber) {
		ServiceCode serviceCode = requireServiceCode(principal);

		return response(service.findPremiumPayment(serviceCode, contractId, installmentNumber));
	}

	@GetMapping("/claim-payouts/{payoutId}")
	public ResponseEntity<InternalTransactionResponse> findClaimPayout(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal, @PathVariable("payoutId") long payoutId) {
		ServiceCode serviceCode = requireServiceCode(principal);

		return response(service.findClaimPayout(serviceCode, payoutId));
	}

	@GetMapping("/salary-payments/{workAssignmentId}")
	public ResponseEntity<InternalTransactionResponse> findSalaryPayment(
		@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@PathVariable("workAssignmentId") long workAssignmentId) {
		ServiceCode serviceCode = requireServiceCode(principal);

		return response(service.findSalaryPayment(serviceCode, workAssignmentId));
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