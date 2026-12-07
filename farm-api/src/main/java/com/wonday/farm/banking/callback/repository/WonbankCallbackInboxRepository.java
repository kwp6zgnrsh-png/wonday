package com.wonday.farm.banking.callback.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface WonbankCallbackInboxRepository extends JpaRepository<WonbankCallbackInbox, Long> {

	Optional<WonbankCallbackInbox> findByEventRef(String eventRef);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankCallbackInbox> findLockedByEventRef(String eventRef);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select inbox
		from WonbankCallbackInbox inbox
		where inbox.id = :inboxId
		""")
	Optional<WonbankCallbackInbox> findByIdForUpdate(@Param("inboxId") long inboxId);
}