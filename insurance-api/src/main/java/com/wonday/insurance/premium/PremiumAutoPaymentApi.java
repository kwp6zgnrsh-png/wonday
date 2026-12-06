package com.wonday.insurance.premium;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/contracts/{contractId}/auto-payment", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
class PremiumAutoPaymentApi {

	private final PremiumAutoPaymentService service;

	@GetMapping
	ResponseEntity<PremiumAutoPaymentView> find(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(service.find(member.memberId(), parseContractId(contractId)));
	}

	@PutMapping
	ResponseEntity<PremiumAutoPaymentView> enable(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(service.enable(member.memberId(), parseContractId(contractId)));
	}

	@DeleteMapping
	ResponseEntity<Void> disable(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId) {
		service.disable(member.memberId(), parseContractId(contractId));

		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	private long parseContractId(String value) {
		if (!value.matches("[1-9][0-9]{0,18}")) {
			throw invalidRequest();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidRequest();
		}
	}

	private PremiumBillingException invalidRequest() {
		return new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_CONTRACT_ID", "보험 계약 ID를 확인해 주세요.");
	}
}