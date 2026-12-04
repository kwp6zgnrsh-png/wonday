package com.wonday.wonbankapi.notification.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.notification.dto.BankNotificationDelivery;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import jakarta.persistence.LockModeType;

public interface BankNotificationRepository extends JpaRepository<BankNotification, Long> {

	Optional<BankNotification> findByOutboxEventIdAndEntryId(Long outboxEventId, Long entryId);

	long countByCustomerIdAndReadAtIsNull(Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<BankNotification> findByNotificationRefAndCustomerId(String notificationRef, Long customerId);

	@Query("""
		select notification.id as id,
		       notification.notificationRef as notificationRef,
		       account.accountRef as accountRef,
		       transaction.transactionRef as transactionRef,
		       transaction.transactionType as transactionType,
		       entry.amountSigned as amountSigned,
		       entry.currency as currency,
		       entry.recordedAt as recordedAt,
		       notification.createdAt as createdAt,
		       notification.readAt as readAt
		from BankNotification notification,
		     BankEntry entry,
		     BankTransaction transaction,
		     BankAccount account
		where notification.entryId = entry.id
		  and notification.transactionId = transaction.id
		  and notification.accountId = account.id
		  and entry.transactionId = transaction.id
		  and entry.accountId = account.id
		  and notification.customerId = :customerId
		  and account.customerId = :customerId
		  and (:beforeId is null or notification.id < :beforeId)
		  and (:unreadOnly = false or notification.readAt is null)
		order by notification.id desc
		""")
	List<NotificationRow> findInbox(@Param("customerId") Long customerId, @Param("beforeId") @Nullable Long beforeId,
		@Param("unreadOnly") boolean unreadOnly, Pageable pageable);

	@Query("""
		select new com.wonday.wonbankapi.notification.dto.BankNotificationDelivery(
			notification.customerId,
			notification.notificationRef
		)
		from BankNotification notification, BankCustomer customer
		where notification.customerId = customer.id
		  and notification.outboxEventId = :eventId
		  and customer.status = :customerStatus
		order by notification.id asc
		""")
	List<BankNotificationDelivery> findDeliveryTargets(
		@Param("eventId") Long eventId,
		@Param("customerStatus") CustomerStatus customerStatus
	);

	interface NotificationRow {

		Long getId();

		String getNotificationRef();

		String getAccountRef();

		String getTransactionRef();

		TransactionType getTransactionType();

		long getAmountSigned();

		String getCurrency();

		LocalDateTime getRecordedAt();

		LocalDateTime getCreatedAt();

		@Nullable LocalDateTime getReadAt();
	}
}