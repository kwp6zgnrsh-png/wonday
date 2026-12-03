package com.wonday.wonbankapi.transaction.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {

	Optional<BankTransaction> findByTransactionRefAndClientService(String transactionRef, ClientService clientService);

	Optional<BankTransaction> findByClientServiceAndTransactionTypeAndBusinessReference(ClientService clientService,
		TransactionType transactionType, String businessReference);
}