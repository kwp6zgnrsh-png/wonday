package com.wonday.wonbankapi.payout.service;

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
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class ClaimPayoutService {

	public static final String OPERATION = "CLAIM_PAYOUT";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:claim-payout:v3";

	private static final String PREVIOUS_FINGERPRINT_VERSION = "wonbank:idempotency:claim-payout:v2";

	private static final String LEGACY_FINGERPRINT_VERSION = "wonbank:idempotency:claim-payout:v1";

	private final IdempotencyService idempotencyService;
	private final ClaimPayoutProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse pay(ServiceCode serviceCode, ClaimPayoutRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험금 지급을 요청할 수 있습니다.");
		}

		Objects.requireNonNull(request, "보험금 지급 요청이 필요합니다.");

		String fingerprint = calculateFingerprint(request);

		return idempotencyService.execute(ClientService.INSURANCE, OPERATION, request.businessReference(), fingerprint,
			(storedFingerprint, storedPayload) -> matchesLegacyFingerprint(request, storedFingerprint, storedPayload),
			requestId -> {
				// 새 거래일 때만 실행된다.
				// 공용 계좌 설정 확인은 Processor에서 수행한다.
				ClaimPayoutResponse response = processor.process(serviceCode, request);

				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private String calculateFingerprint(ClaimPayoutRequest request) {
		MessageDigest digest = createRequestDigest(request, FINGERPRINT_VERSION);

		updateField(digest, Long.toString(request.attemptNumber()));
		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		return HexFormat.of().formatHex(digest.digest());
	}

	private boolean matchesLegacyFingerprint(ClaimPayoutRequest request, String storedFingerprint,
		String storedPayload) {
		// 과거 요청에는 시도 번호가 없으므로 최초 시도에서만 호환한다.
		if (request.attemptNumber() != 1L) {
			return false;
		}

		MessageDigest previous = createRequestDigest(request, PREVIOUS_FINGERPRINT_VERSION);

		updateField(previous, Long.toString(request.amount()));
		updateField(previous, "KRW");

		String previousFingerprint = HexFormat.of().formatHex(previous.digest());

		if (storedFingerprint.equals(previousFingerprint)) {
			return true;
		}

		ClaimPayoutResponse storedResponse = objectMapper.readValue(storedPayload, ClaimPayoutResponse.class);

		String originalInsurerAccountRef = Objects.requireNonNull(storedResponse.insurerAccountRef(),
			"기존 지급 결과의 보험사 계좌가 필요합니다.");

		MessageDigest legacy = createRequestDigest(request, LEGACY_FINGERPRINT_VERSION);

		updateField(legacy, originalInsurerAccountRef);
		updateField(legacy, Long.toString(request.amount()));
		updateField(legacy, "KRW");

		return storedFingerprint.equals(HexFormat.of().formatHex(legacy.digest()));
	}

	private MessageDigest createRequestDigest(ClaimPayoutRequest request, String version) {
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