package com.wonday.farm.banking.onewon.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;

/* kwp6zgnrsh */
@Component
public class WonbankOneWonRequestFingerprint {

	private final @Nullable SecretKeySpec key;

	public WonbankOneWonRequestFingerprint(WonbankProperties properties,
		@Value("${farm.wonbank.request-hmac-key:}") String encodedKey) {
		this.key = decodeKey(encodedKey);

		if (properties.enabled() && key == null) {
			throw new IllegalArgumentException("원뱅킹 연동에는 별도 32바이트 Base64 요청 HMAC 키가 필요합니다.");
		}
	}

	public String fingerprint(WonbankOneWonStartRequest request) {
		Objects.requireNonNull(request, "인증 시작 요청이 필요합니다.");

		SecretKeySpec configuredKey = key;

		if (configuredKey == null) {
			throw new IllegalStateException("원뱅킹 요청 검증 키가 설정되지 않았습니다.");
		}

		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(configuredKey);

			update(mac, "farm:wonbank:one-won-start:v1");
			update(mac, request.externalMemberId());
			update(mac, request.name());
			update(mac, request.nationalityType().name());
			update(mac, request.phone());

			// 하이픈 표기 차이는 동일한 번호로 취급한다.
			update(mac, request.identityNumber().replace("-", ""));
			update(mac, request.bankCode());
			update(mac, request.accountNumber().replace("-", ""));

			return HexFormat.of().formatHex(mac.doFinal());
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("원뱅킹 인증 요청 검증값을 생성하지 못했습니다.");
		}
	}

	public boolean matches(String expected, WonbankOneWonStartRequest request) {
		if (expected == null || !expected.matches("[0-9a-f]{64}")) {
			return false;
		}

		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
			fingerprint(request).getBytes(StandardCharsets.US_ASCII));
	}

	private static void update(Mac mac, String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);

		try {
			mac.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());

			mac.update(bytes);
		} finally {
			Arrays.fill(bytes, (byte)0);
		}
	}

	private static @Nullable SecretKeySpec decodeKey(String encoded) {
		if (encoded == null || encoded.isBlank()) {
			return null;
		}

		byte[] decoded = null;

		try {
			decoded = Base64.getDecoder().decode(encoded);

			if (decoded.length != 32) {
				return null;
			}

			return new SecretKeySpec(decoded, "HmacSHA256");
		} catch (IllegalArgumentException exception) {
			return null;
		} finally {
			if (decoded != null) {
				Arrays.fill(decoded, (byte)0);
			}
		}
	}
}