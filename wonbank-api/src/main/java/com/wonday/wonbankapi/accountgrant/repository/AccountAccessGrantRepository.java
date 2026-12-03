package com.wonday.wonbankapi.accountgrant.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;

import jakarta.persistence.LockModeType;

public interface AccountAccessGrantRepository extends JpaRepository<AccountAccessGrant, Long> {

	Optional<AccountAccessGrant> findByGrantRefAndCustomerId(String grantRef, Long customerId);

	Optional<AccountAccessGrant> findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(Long linkId, Long accountId,
		Scope scope);

	List<AccountAccessGrant> findByCustomerIdAndRevokedAtIsNullOrderByIdDesc(Long customerId);

	List<AccountAccessGrant> findByCustomerIdOrderByIdDesc(Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<AccountAccessGrant> findForRevokeByGrantRefAndCustomerId(String grantRef, Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<AccountAccessGrant> findForVerificationByGrantRefAndCustomerId(String grantRef, Long customerId);

	Optional<PaymentTarget> findPaymentTargetByGrantRefAndCustomerId(String grantRef, Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<AccountAccessGrant> findForPaymentByGrantRefAndCustomerId(String grantRef, Long customerId);

	Optional<SalaryGrantTarget> findSalaryTargetByGrantRefAndCustomerId(String grantRef, Long customerId);

	interface SalaryGrantTarget {

		Long getId();

		Long getAccountId();

		Long getLinkId();
	}

	interface PaymentTarget {

		Long getAccountId();

		Long getLinkId();
	}
}