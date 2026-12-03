package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberAccessService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AdminClaimRejectionService {
	private final MemberAccessService members;
	private final AdminClaimRepository visibleClaims;
	private final ClaimRepository claims;
	private final ClaimHistoryRepository history;
	private final Clock clock;

	@Transactional
	public void reject(long adminId, String rawId, String reason, java.time.OffsetDateTime expectedUpdatedAt) {
		members.lockAdmin(adminId);
		long claimId = AdminClaimQueryService.id(rawId);
		var claim = claims.lockById(claimId).orElseThrow(AdminClaimQueryException::notFound);
		visibleClaims.visibleId(claimId).orElseThrow(AdminClaimQueryException::notFound);
		if (expectedUpdatedAt == null || !claim.getUpdatedAt().equals(expectedUpdatedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()))
			throw new AdminClaimQueryException(org.springframework.http.HttpStatus.CONFLICT, "CLAIM_STATE_CHANGED", "Claim has changed; reload the claim");
		var now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		claim.reject(now);
		history.save(new ClaimHistory(claimId, adminId, reason.strip(), claim.getUpdatedAt()));
	}
}
