package com.wonday.insurance.banking;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WonbankCallbackInboxRepository extends JpaRepository<WonbankCallbackInbox, Long> {

	Optional<WonbankCallbackInbox> findByEventRef(String eventRef);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankCallbackInbox> findLockedByEventRef(String eventRef);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankCallbackInbox> findForUpdateById(Long id);
}