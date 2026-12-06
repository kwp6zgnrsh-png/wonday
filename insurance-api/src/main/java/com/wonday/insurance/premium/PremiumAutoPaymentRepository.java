package com.wonday.insurance.premium;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface PremiumAutoPaymentRepository extends JpaRepository<PremiumAutoPayment, Long> {

	Optional<PremiumAutoPayment> findByContractId(long contractId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<PremiumAutoPayment> findForUpdateByContractId(long contractId);
}