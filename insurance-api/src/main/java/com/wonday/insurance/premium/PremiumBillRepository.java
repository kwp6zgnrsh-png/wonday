package com.wonday.insurance.premium;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface PremiumBillRepository extends JpaRepository<PremiumBill, Long> {

	List<PremiumBill> findByContractIdOrderByInstallmentNumberAsc(long contractId);

	Optional<PremiumBill> findByContractIdAndInstallmentNumber(long contractId, int installmentNumber);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<PremiumBill> findForUpdateByContractIdAndInstallmentNumber(long contractId, int installmentNumber);
}