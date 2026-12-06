package com.wonday.wonbankapi.payout.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.payout.entity.ClaimPayoutControl;

import jakarta.persistence.LockModeType;

public interface ClaimPayoutControlRepository extends JpaRepository<ClaimPayoutControl, Long> {

	Optional<ClaimPayoutControl> findByPayoutId(long payoutId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ClaimPayoutControl> findForUpdateByPayoutId(long payoutId);
}