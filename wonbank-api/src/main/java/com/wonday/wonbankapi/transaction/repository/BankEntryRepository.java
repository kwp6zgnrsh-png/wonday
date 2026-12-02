package com.wonday.wonbankapi.transaction.repository;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

public interface BankEntryRepository extends JpaRepository<BankEntry, Long> {

	List<BankEntry> findByTransactionIdOrderByEntryNoAsc(Long transactionId);

	@Query("""
		select entry.id as entryId,
		       tx.transactionRef as transactionRef,
		       tx.transactionType as transactionType,
		       entry.amountSigned as amountSigned,
		       entry.currency as currency,
		       tx.depositorName as depositorName,
		       entry.recordedAt as recordedAt
		from BankEntry entry, BankTransaction tx, BankAccount account
		where entry.transactionId = tx.id
		  and entry.accountId = account.id
		  and account.id = :accountId
		  and account.customerId = :customerId
		  and tx.status = :transactionStatus
		  and (:beforeId is null or entry.id < :beforeId)
		order by entry.id desc
		""")
	List<TransactionHistoryRow> findHistory(@Param("accountId") Long accountId, @Param("customerId") Long customerId,
		@Param("beforeId") Long beforeId, @Param("transactionStatus") Status transactionStatus, Pageable pageable);

	interface TransactionHistoryRow {

		Long getEntryId();

		String getTransactionRef();

		TransactionType getTransactionType();

		long getAmountSigned();

		String getCurrency();

		String getDepositorName();

		LocalDateTime getRecordedAt();
	}
}