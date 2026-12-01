package com.wonday.wonbankapi.account.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.wonday.wonbankapi.account.entity.BankAccount;

public interface BankAccountRepository extends JpaRepository<BankAccount, Long> {

	List<BankAccount> findAllByCustomerIdOrderByIdDesc(Long customerId);

	Optional<BankAccount> findByAccountRefAndCustomerId(String accountRef, Long customerId);

	boolean existsByBankCodeAndAccountNumberHmac(String bankCode, String accountNumberHmac);
}