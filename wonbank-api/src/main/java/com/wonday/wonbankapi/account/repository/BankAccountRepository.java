package com.wonday.wonbankapi.account.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.account.entity.BankAccount;

import jakarta.persistence.LockModeType;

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

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankAccount> findForGrantByAccountRefAndCustomerId(String accountRef, Long customerId);

	List<AccountRefView> findByIdIn(List<Long> accountIds);

	List<AccountRefView> findByCustomerIdAndIdIn(Long customerId, List<Long> accountIds);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankAccount> findForBalanceChangeById(Long id);

	Optional<TransferTarget> findTargetByAccountRef(String accountRef);

	Optional<TransferTarget> findTargetByBankCodeAndAccountNumberHmacAndCustomerId(String bankCode,
		String accountNumberHmac, Long customerId);

	List<BankAccount> findByCustomerIdAndAccountTypeOrderByIdAsc(Long customerId, BankAccount.AccountType accountType);

	Optional<TransferTarget> findTargetByBankCodeAndAccountNumberHmac(String bankCode, String accountNumberHmac);

	Optional<TransferTarget> findTargetByAccountRefAndCustomerId(String accountRef, Long customerId);

	Optional<FundingTarget> findFundingTargetByAccountRef(String accountRef);

    @Query("select a.accountNumberCiphertext from BankAccount a where a.accountRef = :ref and a.customerId = :owner and a.currency = 'USD'")
    Optional<String> findUsdCiphertext(@Param("ref") String ref, @Param("owner") Long owner);

	interface FundingTarget {

		Long getId();

		Long getCustomerId();
	}

	interface TransferTarget {
		Long getId();
	}

	interface AccountRefView {

		Long getId();

		String getAccountRef();
	}

	interface KeyVerificationRow {

		Long getId();

		String getBankCode();

		String getAccountNumberCiphertext();

		String getAccountNumberHmac();
	}
}