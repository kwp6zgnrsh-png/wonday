package com.wonday.wonbankapi.accountverification.service;

import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationResponse;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class AccountVerificationService {

	private final AccountVerificationFingerprint fingerprintCalculator;
	private final IdempotencyService idempotencyService;
	private final AccountVerificationProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse verify(ServiceCode serviceCode, String requestKey, AccountVerificationRequest request) {
		Objects.requireNonNull(serviceCode, "호출 서비스가 필요합니다.");

		// 지문 계산 과정에서 요청 형식도 검증한다.
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		String fingerprint = fingerprintCalculator.calculate(clientService, request);

		AccountVerificationRequest normalized = new AccountVerificationRequest(request.externalMemberId(),
			UUID.fromString(request.grantRef()).toString(), UUID.fromString(request.accountRef()).toString());

		return idempotencyService.execute(clientService, AccountVerificationFingerprint.OPERATION, requestKey,
			fingerprint, requestId -> {
				AccountVerificationResponse response = processor.verify(requestId, serviceCode, normalized);

				int statusCode = switch (response.result()) {
					case VERIFIED -> HttpStatus.OK.value();
					case INACTIVE -> HttpStatus.CONFLICT.value();
					case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE.value();
					default -> HttpStatus.FORBIDDEN.value();
				};

				return new IdempotencyResponse(statusCode, objectMapper.writeValueAsString(response));
			});
	}
}