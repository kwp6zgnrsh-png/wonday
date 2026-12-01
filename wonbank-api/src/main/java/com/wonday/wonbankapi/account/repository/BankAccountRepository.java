package com.wonday.wonbankapi.account.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.account.entity.BankAccount;

public interface BankAccountRepository extends JpaRepository<BankAccount, Long> {

	List<BankAccount> findAllByCustomerIdOrderByIdDesc(Long customerId);

	Optional<BankAccount> findByAccountRefAndCustomerId(String accountRef, Long customerId);

	boolean existsByBankCodeAndAccountNumberHmac(String bankCode, String accountNumberHmac);

	@Query("""
		select account.id as id,
		       account.bankCode as bankCode,
		       account.accountNumberCiphertext as accountNumberCiphertext,
		       account.accountNumberHmac as accountNumberHmac
		from BankAccount account
		where account.id > :afterId
		order by account.id asc
		""")
	List<KeyVerificationRow> findForKeyVerification(@Param("afterId") Long afterId, Pageable pageable);

	interface KeyVerificationRow {

		Long getId();

		String getBankCode();

		String getAccountNumberCiphertext();

		String getAccountNumberHmac();
	}
}