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
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class PremiumPaymentService {

	public static final String OPERATION = "PREMIUM_PAYMENT";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:premium-payment:v1";

	private final IdempotencyService idempotencyService;
	private final PremiumPaymentProcessor processor;
	private final InsurerAccountSettings insurerSettings;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse pay(ServiceCode serviceCode, PremiumPaymentRequest request) {
		// 기존 성공 응답 재조회도 보험 서버만 허용한다.
		if (serviceCode != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험료 수납을 요청할 수 있습니다.");
		}

		Objects.requireNonNull(request, "보험료 수납 요청이 필요합니다.");

		String insurerAccountRef = insurerSettings.requireOperatingAccountRef();

		String fingerprint = calculateFingerprint(request, insurerAccountRef);

		return idempotencyService.execute(ClientService.INSURANCE, OPERATION, request.businessReference(), fingerprint,
			requestId -> {
				PremiumPaymentResponse response = processor.process(serviceCode, request);

				// 직렬화 실패도 트랜잭션 밖으로 전달해 전체 롤백한다.
				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private String calculateFingerprint(PremiumPaymentRequest request, String insurerAccountRef) {
		MessageDigest digest = sha256();

		updateField(digest, FINGERPRINT_VERSION);
		updateField(digest, ClientService.INSURANCE.name());
		updateField(digest, OPERATION);
		updateField(digest, request.businessReference());
		updateField(digest, request.externalMemberId());
		updateField(digest, request.grantRef());
		updateField(digest, insurerAccountRef);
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