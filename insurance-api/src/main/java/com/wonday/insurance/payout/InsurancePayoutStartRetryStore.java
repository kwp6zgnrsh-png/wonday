package com.wonday.insurance.payout;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class InsurancePayoutStartRetryStore {

	private final InsurancePayoutRepository payouts;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void defer(long claimCaseId) {
		Optional<InsurancePayout> found = payouts.findForUpdateByClaimCaseId(claimCaseId);

		if (found.isEmpty()) {
			return;
		}

		InsurancePayout payout = found.orElseThrow();

		entityManager.refresh(payout, LockModeType.PESSIMISTIC_WRITE);

		// 이미 요청을 보냈다면 최초 요청과 기존 선점을 건드리지 않는다.
		if (payout.getStatus() != InsurancePayout.Status.READY) {
			return;
		}

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		payout.deferPaymentStart("PAYOUT_START_UNAVAILABLE", now.plusSeconds(60), now);

		payouts.flush();
	}
}