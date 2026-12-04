package com.wonday.wonbankapi.outbox.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent.Status;

import jakarta.persistence.LockModeType;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

	Optional<OutboxEvent> findByTransactionIdAndEventType(Long transactionId, String eventType);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select event
		from OutboxEvent event
		where event.id = :eventId
		""")
	Optional<OutboxEvent> findForNotificationById(@Param("eventId") Long eventId);

	@Query("""
		select event.id
		from OutboxEvent event
		where event.attemptCount < 2147483647
		  and (
		      (
		          event.status in :readyStatuses
		          and event.nextAttemptAt <= :now
		      )
		      or
		      (
		          event.status = :processingStatus
		          and event.lockedUntil <= :now
		      )
		  )
		order by
		    case
		        when event.status = :processingStatus
		            then event.lockedUntil
		        else event.nextAttemptAt
		    end asc,
		    event.id asc
		""")
	List<Long> findClaimableIds(@Param("readyStatuses") List<Status> readyStatuses,
		@Param("processingStatus") Status processingStatus, @Param("now") LocalDateTime now, Pageable pageable);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update OutboxEvent event
		set event.status = :processingStatus,
		    event.attemptCount = event.attemptCount + 1,
		    event.lockToken = :lockToken,
		    event.lockedUntil = :lockedUntil,
		    event.publishedAt = null
		where event.id = :eventId
		  and event.attemptCount < 2147483647
		  and :lockedUntil > :now
		  and :lockedUntil > event.occurredAt
		  and (
		      (
		          event.status in :readyStatuses
		          and event.nextAttemptAt <= :now
		      )
		      or
		      (
		          event.status = :processingStatus
		          and event.lockedUntil <= :now
		      )
		  )
		""")
	int tryClaim(@Param("eventId") Long eventId, @Param("readyStatuses") List<Status> readyStatuses,
		@Param("processingStatus") Status processingStatus, @Param("lockToken") String lockToken,
		@Param("now") LocalDateTime now, @Param("lockedUntil") LocalDateTime lockedUntil);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update OutboxEvent event
		set event.status = :publishedStatus,
		    event.publishedAt = :now,
		    event.lockToken = null,
		    event.lockedUntil = null,
		    event.lastErrorCode = null
		where event.id = :eventId
		  and event.status = :processingStatus
		  and event.lockToken = :lockToken
		  and event.lockedUntil > :now
		  and event.occurredAt <= :now
		""")
	int markPublished(@Param("eventId") Long eventId, @Param("processingStatus") Status processingStatus,
		@Param("publishedStatus") Status publishedStatus, @Param("lockToken") String lockToken,
		@Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update OutboxEvent event
		set event.status = :failedStatus,
		    event.nextAttemptAt = :nextAttemptAt,
		    event.lockToken = null,
		    event.lockedUntil = null,
		    event.lastErrorCode = :errorCode
		where event.id = :eventId
		  and event.status = :processingStatus
		  and event.lockToken = :lockToken
		  and event.lockedUntil > :now
		  and :nextAttemptAt > :now
		  and :nextAttemptAt >= event.occurredAt
		""")
	int markRetryable(@Param("eventId") Long eventId, @Param("processingStatus") Status processingStatus,
		@Param("failedStatus") Status failedStatus, @Param("lockToken") String lockToken,
		@Param("now") LocalDateTime now, @Param("nextAttemptAt") LocalDateTime nextAttemptAt,
		@Param("errorCode") String errorCode);
}