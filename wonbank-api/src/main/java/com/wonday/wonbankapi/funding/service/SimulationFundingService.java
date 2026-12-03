package com.wonday.wonbankapi.funding.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;

import tools.jackson.databind.ObjectMapper;

@Service
public class SimulationFundingService {

	public static final String OPERATION = "MOCK_FUNDING";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:mock-funding:v1";

	private final BankCustomerRepository customers;
	private final IdempotencyService idempotencyService;
	private final SimulationFundingProcessor processor;
	private final ObjectMapper objectMapper;
	private final String targetAccountRef;

	public SimulationFundingService(BankCustomerRepository customers, IdempotencyService idempotencyService,
		SimulationFundingProcessor processor, ObjectMapper objectMapper,
		@Value("${wonbank.one-won.source-account-ref:}") String targetAccountRef) {
		this.customers = customers;
		this.idempotencyService = idempotencyService;
		this.processor = processor;
		this.objectMapper = objectMapper;
		this.targetAccountRef = normalizeConfiguredRef(targetAccountRef);
	}

	public IdempotencyResponse fund(Long administratorId, SimulationFundingRequest request) {
		// 저장된 응답을 재조회하는 요청도 현재 관리자 권한을 확인한다.
		requireAdministrator(administratorId);

		Objects.requireNonNull(request, "모의 자금 공급 요청이 필요합니다.");

		String fingerprint = calculateFingerprint(request);

		return idempotencyService.execute(ClientService.WONBANK, OPERATION, request.fundingRef(), fingerprint,
			requestId -> {
				SimulationFundingResponse response = processor.process(request);

				// 직렬화도 트랜잭션 안에서 수행한다.
				// 실패하면 잔액·거래·원장·멱등성 기록이 함께 롤백된다.
				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private void requireAdministrator(Long administratorId) {
		if (administratorId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}

		BankCustomer administrator = customers.findById(administratorId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (administrator.getStatus() != CustomerStatus.ACTIVE
			|| administrator.getCustomerRole() != CustomerRole.ADMIN) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
		}
	}

	private String calculateFingerprint(SimulationFundingRequest request) {
		MessageDigest digest = sha256();

		updateField(digest, FINGERPRINT_VERSION);
		updateField(digest, ClientService.WONBANK.name());
		updateField(digest, OPERATION);
		updateField(digest, request.fundingRef());
		updateField(digest, targetAccountRef);
		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		return HexFormat.of().formatHex(digest.digest());
	}

	private void updateField(MessageDigest digest, String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);

		byte[] length = ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array();

		digest.update(length);
		digest.update(bytes);
	}

	private MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", exception);
		}
	}

	private static String normalizeConfiguredRef(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw new IllegalArgumentException();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException("WONBANK_ONE_WON_SOURCE_ACCOUNT_REF는 UUID 형식이어야 합니다.", exception);
		}
	}
}