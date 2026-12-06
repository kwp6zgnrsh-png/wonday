package com.wonday.insurance.payout;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.claim.ClaimPayoutAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class InsurancePayoutQueryService {

	private final ClaimPayoutAccessService access;
	private final InsurancePayoutRepository payouts;

	public InsurancePayoutView findOwned(long memberId, String rawClaimId) {
		long claimCaseId = parseClaimId(rawClaimId);

		// 타인 청구인지 먼저 확인하고 지급 건은 그다음 조회한다.
		access.requireOwned(memberId, claimCaseId);

		return find(claimCaseId);
	}

	public InsurancePayoutView findForAdmin(long adminId, String rawClaimId) {
		long claimCaseId = parseClaimId(rawClaimId);

		access.requireAdminVisible(adminId, claimCaseId);

		return find(claimCaseId);
	}

	private InsurancePayoutView find(long claimCaseId) {
		InsurancePayout payout = payouts.findByClaimCaseId(claimCaseId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "조회할 지급 건이 없습니다."));

		return InsurancePayoutView.from(payout);
	}

	private long parseClaimId(String value) {
		if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
			throw invalidClaimId();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidClaimId();
		}
	}

	private ResponseStatusException invalidClaimId() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "청구 ID는 양의 10진수 long 형식이어야 합니다.");
	}
}