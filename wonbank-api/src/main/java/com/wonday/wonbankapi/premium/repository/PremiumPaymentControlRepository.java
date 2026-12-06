package com.wonday.wonbankapi.premium.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;

import jakarta.persistence.LockModeType;

public interface PremiumPaymentControlRepository extends JpaRepository<PremiumPaymentControl, Long> {

	Optional<PremiumPaymentControl> findByContractIdAndInstallmentNumber(long contractId, long installmentNumber);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<PremiumPaymentControl> findForUpdateByContractIdAndInstallmentNumber(long contractId,
		long installmentNumber);
}