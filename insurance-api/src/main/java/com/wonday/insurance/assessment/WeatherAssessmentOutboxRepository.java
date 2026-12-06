package com.wonday.insurance.assessment;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/* kwp6zgnrsh */
interface WeatherAssessmentOutboxRepository extends JpaRepository<WeatherAssessmentOutbox, Long> {

	@Query("""
		select event.id
		from WeatherAssessmentOutbox event
		where event.eventType = :eventType
		  and event.attemptCount < 2147483647
		  and (
		      (
		          event.publishStatus in ('PENDING', 'FAILED')
		          and event.nextAttemptAt <= :now
		      )
		      or
		      (
		          event.publishStatus = 'PROCESSING'
		          and event.lockedUntil <= :now
		      )
		  )
		order by
		    case
		        when event.publishStatus = 'PROCESSING'
		            then event.lockedUntil
		        else event.nextAttemptAt
		    end asc,
		    event.id asc
		""")
	List<Long> findClaimableIds(@Param("eventType") String eventType, @Param("now") LocalDateTime now,
		Pageable pageable);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update WeatherAssessmentOutbox event
		set event.publishStatus = 'PROCESSING',
		    event.attemptCount = event.attemptCount + 1,
		    event.lockToken = :lockToken,
		    event.lockedUntil = :lockedUntil,
		    event.publishedAt = null
		where event.id = :eventId
		  and event.eventType = :eventType
		  and event.attemptCount < 2147483647
		  and :lockedUntil > :now
		  and :lockedUntil > event.createdAt
		  and (
		      (
		          event.publishStatus in ('PENDING', 'FAILED')
		          and event.nextAttemptAt <= :now
		      )
		      or
		      (
		          event.publishStatus = 'PROCESSING'
		          and event.lockedUntil <= :now
		      )
		  )
		""")
	int tryClaim(@Param("eventId") Long eventId, @Param("eventType") String eventType,
		@Param("lockToken") String lockToken, @Param("now") LocalDateTime now,
		@Param("lockedUntil") LocalDateTime lockedUntil);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update WeatherAssessmentOutbox event
		set event.publishStatus = 'PUBLISHED',
		    event.publishedAt = :now,
		    event.lockToken = null,
		    event.lockedUntil = null,
		    event.lastErrorCode = null
		where event.id = :eventId
		  and event.eventType = :eventType
		  and event.publishStatus = 'PROCESSING'
		  and event.lockToken = :lockToken
		  and event.lockedUntil > :now
		  and event.createdAt <= :now
		""")
	int markPublished(@Param("eventId") Long eventId, @Param("eventType") String eventType,
		@Param("lockToken") String lockToken, @Param("now") LocalDateTime now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
		update WeatherAssessmentOutbox event
		set event.publishStatus = 'FAILED',
		    event.nextAttemptAt = :nextAttemptAt,
		    event.publishedAt = null,
		    event.lockToken = null,
		    event.lockedUntil = null,
		    event.lastErrorCode = :errorCode,
		    event.lastFailedAt = :now
		where event.id = :eventId
		  and event.eventType = :eventType
		  and event.publishStatus = 'PROCESSING'
		  and event.lockToken = :lockToken
		  and event.lockedUntil > :now
		  and :nextAttemptAt > :now
		  and :nextAttemptAt >= event.createdAt
		""")
	int markRetryable(@Param("eventId") Long eventId, @Param("eventType") String eventType,
		@Param("lockToken") String lockToken, @Param("now") LocalDateTime now,
		@Param("nextAttemptAt") LocalDateTime nextAttemptAt, @Param("errorCode") String errorCode);
}
