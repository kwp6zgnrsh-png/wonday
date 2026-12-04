package com.wonday.wonbankapi.transaction.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public interface BankTransactionRepository extends JpaRepository<BankTransaction, Long> {

	Optional<BankTransaction> findByTransactionRefAndClientService(String transactionRef, ClientService clientService);

	Optional<BankTransaction> findByClientServiceAndTransactionTypeAndBusinessReference(ClientService clientService,
		TransactionType transactionType, String businessReference);

	@Query("""
		select tx.businessReference as transferRef,
		       tx.transactionRef as transactionRef,
		       source.accountRef as sourceAccountRef,
		       destination.bankCode as destinationBankCode,
		       destination.lastFour as destinationLastFour,
		       tx.amount as amount,
		       tx.currency as currency,
		       tx.status as status,
		       tx.failureCode as failureCode,
		       tx.requestedAt as requestedAt,
		       tx.completedAt as completedAt
		from BankTransaction tx, BankAccount source, BankAccount destination
		where tx.sourceAccountId = source.id
		  and tx.destinationAccountId = destination.id
		  and source.customerId = :customerId
		  and tx.clientService = :clientService
		  and tx.transactionType = :transactionType
		  and tx.businessReference = :transferRef
		""")
	Optional<TransferResultRow> findOwnedTransferResult(@Param("customerId") Long customerId,
		@Param("clientService") ClientService clientService, @Param("transactionType") TransactionType transactionType,
		@Param("transferRef") String transferRef);

	interface TransferResultRow {

		String getTransferRef();

		String getTransactionRef();

		String getSourceAccountRef();

		String getDestinationBankCode();

		String getDestinationLastFour();

		long getAmount();

		String getCurrency();

		Status getStatus();

		@Nullable String getFailureCode();

		LocalDateTime getRequestedAt();

		@Nullable LocalDateTime getCompletedAt();
	}
}