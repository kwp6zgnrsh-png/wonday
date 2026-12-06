package com.wonday.insurance.payout;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequiredArgsConstructor
class InsurancePayoutQueryApi {

	private final InsurancePayoutQueryService queries;

	@GetMapping(value = "/api/claims/{claimId}/payout", produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<InsurancePayoutView> findOwned(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable String claimId) {
		return response(queries.findOwned(member.memberId(), claimId));
	}

	@GetMapping(value = "/api/admin/claims/{claimId}/payout", produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<InsurancePayoutView> findForAdmin(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId) {
		return response(queries.findForAdmin(admin.memberId(), claimId));
	}

	private ResponseEntity<InsurancePayoutView> response(InsurancePayoutView view) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
	}
}