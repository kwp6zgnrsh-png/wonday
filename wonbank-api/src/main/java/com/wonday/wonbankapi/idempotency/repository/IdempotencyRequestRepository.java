package com.wonday.wonbankapi.idempotency.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

public interface IdempotencyRequestRepository extends JpaRepository<IdempotencyRequest, Long> {

	Optional<IdempotencyRequest> findByClientServiceAndOperationAndRequestKey(ClientService clientService,
		String operation, String requestKey);
}