package com.wonday.farm.banking.onewon.repository;

import java.util.Collection;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface WonbankOneWonVerificationRepository extends JpaRepository<WonbankOneWonVerification, Long> {

	Optional<WonbankOneWonVerification> findByMemberIdAndRequestRef(long memberId, String requestRef);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankOneWonVerification> findLockedByMemberIdAndRequestRef(long memberId, String requestRef);

	Optional<WonbankOneWonVerification> findByMemberIdAndStatusIn(long memberId, Collection<Status> statuses);
}