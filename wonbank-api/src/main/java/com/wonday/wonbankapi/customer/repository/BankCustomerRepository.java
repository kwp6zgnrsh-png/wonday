package com.wonday.wonbankapi.customer.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.customer.entity.BankCustomer;

import jakarta.persistence.LockModeType;

public interface BankCustomerRepository extends JpaRepository<BankCustomer, Long> {

	boolean existsByLoginId(String loginId);

	Optional<BankCustomer> findByLoginId(String loginId);

	boolean existsByIdentityHmac(String identityHmac);

	Optional<BankCustomer> findByIdentityHmac(String identityHmac);

	boolean existsByIdentityHmacIsNotNull();

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankCustomer> findForMemberLinkByIdentityHmac(String identityHmac);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankCustomer> findForAccountGrantById(Long id);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankCustomer> findForProvisioningByLoginId(String loginId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankCustomer> findForProvisioningByCustomerRef(String customerRef);
}