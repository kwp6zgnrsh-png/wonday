package com.wonday.insurance.premium;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping("/api/contracts/{contractId}/premium-bills")
@RequiredArgsConstructor
class PremiumBillApi {

	private final PremiumBillCreationService creationService;
	private final PremiumBillQueryService queries;

	@PostMapping
	ResponseEntity<List<PremiumBillView>> create(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId) {
		List<PremiumBillView> response = creationService.createIfAbsent(member.memberId(), parseContractId(contractId))
			.stream()
			.map(PremiumBillView::from)
			.toList();

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@GetMapping
	ResponseEntity<List<PremiumBillView>> find(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(queries.find(member.memberId(), parseContractId(contractId)));
	}

	private long parseContractId(String value) {
		if (!value.matches("[1-9][0-9]{0,18}")) {
			throw invalidContractId();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidContractId();
		}
	}

	private PremiumBillingException invalidContractId() {
		return new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_CONTRACT_ID", "보험 계약 ID를 확인해 주세요.");
	}
}