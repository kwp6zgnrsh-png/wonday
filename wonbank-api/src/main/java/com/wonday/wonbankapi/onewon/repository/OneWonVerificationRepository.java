package com.wonday.wonbankapi.onewon.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;

import jakarta.persistence.LockModeType;

public interface OneWonVerificationRepository extends JpaRepository<OneWonVerification, Long> {

	Optional<ConfirmationTarget> findTargetByVerificationRefAndClientServiceAndExternalMemberId(String verificationRef,
		ClientService clientService, String externalMemberId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<OneWonVerification> findForConfirmationByVerificationRefAndClientServiceAndExternalMemberId(
		String verificationRef, ClientService clientService, String externalMemberId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<OneWonVerification> findForCreationByClientServiceAndExternalMemberIdAndStatus(ClientService clientService,
		String externalMemberId, Status status);

	interface ConfirmationTarget {

		Long getCustomerId();

		Long getAccountId();
	}
}