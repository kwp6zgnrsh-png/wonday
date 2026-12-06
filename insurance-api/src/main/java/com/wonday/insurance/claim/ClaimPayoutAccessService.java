package com.wonday.insurance.claim;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.member.MemberAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class ClaimPayoutAccessService {

	private final MemberAccessService members;
	private final ClaimRepository claims;
	private final AdminClaimRepository adminClaims;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public void requireOwned(long memberId, long claimCaseId) {
		members.requireWorker(memberId);

		if (claims.findOwned(memberId, claimCaseId).isEmpty()) {
			throw notFound();
		}
	}

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public void requireAdminVisible(long adminId, long claimCaseId) {
		members.requireAdmin(adminId);

		if (adminClaims.visibleId(claimCaseId).isEmpty()) {
			throw notFound();
		}
	}

	private ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "조회할 청구를 찾을 수 없습니다.");
	}
}