package com.wonday.wonbankapi.accountverification.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.wonday.wonbankapi.accountverification.entity.AccountVerification;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

public interface AccountVerificationRepository extends JpaRepository<AccountVerification, Long> {

	Optional<AccountVerification> findByRequestIdAndClientService(Long requestId, ClientService clientService);

	Optional<AccountVerification> findByVerificationRefAndClientService(String verificationRef,
		ClientService clientService);
}