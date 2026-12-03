package com.wonday.wonbankapi.premium.service;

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
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class PremiumPaymentService {

	public static final String OPERATION = "PREMIUM_PAYMENT";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:premium-payment:v2";

	private static final String LEGACY_FINGERPRINT_VERSION = "wonbank:idempotency:premium-payment:v1";

	private final IdempotencyService idempotencyService;
	private final PremiumPaymentProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse pay(ServiceCode serviceCode, PremiumPaymentRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험료 수납을 요청할 수 있습니다.");
		}

		Objects.requireNonNull(request, "보험료 수납 요청이 필요합니다.");

		String fingerprint = calculateFingerprint(request);

		return idempotencyService.execute(ClientService.INSURANCE, OPERATION, request.businessReference(), fingerprint,
			(storedFingerprint, storedPayload) -> matchesLegacyFingerprint(request, storedFingerprint, storedPayload),
			requestId -> {
				// 새 거래일 때만 실행된다.
				// 공용 계좌 설정 확인은 Processor에서 수행한다.
				PremiumPaymentResponse response = processor.process(serviceCode, request);

				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private String calculateFingerprint(PremiumPaymentRequest request) {
		MessageDigest digest = createRequestDigest(request, FINGERPRINT_VERSION);

		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		return HexFormat.of().formatHex(digest.digest());
	}

	private boolean matchesLegacyFingerprint(PremiumPaymentRequest request, String storedFingerprint,
		String storedPayload) {
		PremiumPaymentResponse storedResponse = objectMapper.readValue(storedPayload, PremiumPaymentResponse.class);

		String originalInsurerAccountRef = Objects.requireNonNull(storedResponse.insurerAccountRef(),
			"기존 보험료 수납 응답에 공용 계좌 참조값이 없습니다.");

		MessageDigest digest = createRequestDigest(request, LEGACY_FINGERPRINT_VERSION);

		// 기존 v1과 동일한 필드 순서를 유지한다.
		updateField(digest, originalInsurerAccountRef);
		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		String legacyFingerprint = HexFormat.of().formatHex(digest.digest());

		return storedFingerprint.equals(legacyFingerprint);
	}

	private MessageDigest createRequestDigest(PremiumPaymentRequest request, String version) {
		MessageDigest digest = sha256();

		updateField(digest, version);
		updateField(digest, ClientService.INSURANCE.name());
		updateField(digest, OPERATION);
		updateField(digest, request.businessReference());
		updateField(digest, request.externalMemberId());
		updateField(digest, request.grantRef());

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