package com.wonday.insurance.payout;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface InsurancePayoutRepository extends JpaRepository<InsurancePayout, Long> {

	Optional<InsurancePayout> findByClaimCaseId(long claimCaseId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<InsurancePayout> findForUpdateByClaimCaseId(long claimCaseId);
}