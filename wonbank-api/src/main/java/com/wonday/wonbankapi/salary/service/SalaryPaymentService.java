package com.wonday.wonbankapi.salary.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class SalaryPaymentService {

	public static final String OPERATION = "SALARY_PAYMENT";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:salary-payment:v2";

	private static final String LEGACY_FINGERPRINT_VERSION = "wonbank:idempotency:salary-payment:v1";

	private final IdempotencyService idempotencyService;
	private final SalaryPaymentProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse pay(ServiceCode serviceCode, SalaryPaymentRequest request) {
		if (serviceCode != ServiceCode.FARM) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "농업 서버만 급여 지급을 요청할 수 있습니다.");
		}

		Objects.requireNonNull(request, "급여 지급 요청이 필요합니다.");

		String fingerprint = calculateFingerprint(request);

		return idempotencyService.execute(ClientService.FARM, OPERATION, request.businessReference(), fingerprint,
			(storedFingerprint, storedPayload) -> matchesLegacyFingerprint(request, storedFingerprint), requestId -> {
				SalaryPaymentResponse response = processor.process(serviceCode, request);

				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private String calculateFingerprint(SalaryPaymentRequest request) {
		MessageDigest digest = createRequestDigest(request, FINGERPRINT_VERSION);

		updateField(digest, Long.toString(request.attemptNumber()));
		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		return HexFormat.of().formatHex(digest.digest());
	}

	private boolean matchesLegacyFingerprint(SalaryPaymentRequest request, String storedFingerprint) {
		if (request.attemptNumber() != 1L) {
			return false;
		}

		MessageDigest digest = createRequestDigest(request, LEGACY_FINGERPRINT_VERSION);

		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		String legacyFingerprint = HexFormat.of().formatHex(digest.digest());

		return legacyFingerprint.equals(storedFingerprint);
	}

	private MessageDigest createRequestDigest(SalaryPaymentRequest request, String version) {
		MessageDigest digest = sha256();

		updateField(digest, version);
		updateField(digest, ClientService.FARM.name());
		updateField(digest, OPERATION);
		updateField(digest, request.businessReference());
		updateField(digest, request.employerExternalMemberId());
		updateField(digest, request.workerExternalMemberId());
		updateField(digest, request.employerGrantRef());
		updateField(digest, request.workerGrantRef());

		return digest;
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