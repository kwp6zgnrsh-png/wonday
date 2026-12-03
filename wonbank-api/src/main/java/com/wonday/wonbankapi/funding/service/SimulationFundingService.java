package com.wonday.wonbankapi.funding.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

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

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class SimulationFundingService {

	public static final String OPERATION = "MOCK_FUNDING";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:mock-funding:v1";

	private final BankCustomerRepository customers;
	private final IdempotencyService idempotencyService;
	private final SimulationFundingProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse fund(Long administratorId, SimulationFundingRequest request) {
		// 기존 성공 응답 재조회도 현재 관리자 권한을 확인한다.
		requireAdministrator(administratorId);

		Objects.requireNonNull(request, "모의 자금 공급 요청이 필요합니다.");

		String fingerprint = calculateFingerprint(request);

		return idempotencyService.execute(ClientService.WONBANK, OPERATION, request.fundingRef(), fingerprint,
			requestId -> {
				// 새로운 요청일 때만 대상 계좌를 검증하고 충전한다.
				SimulationFundingResponse response = processor.process(request);

				// 직렬화 실패도 전달하여 전체 거래를 롤백한다.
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

		// 기존 v1의 필드 순서와 인코딩을 유지한다.
		updateField(digest, FINGERPRINT_VERSION);
		updateField(digest, ClientService.WONBANK.name());
		updateField(digest, OPERATION);
		updateField(digest, request.fundingRef());
		updateField(digest, request.accountRef());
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
}