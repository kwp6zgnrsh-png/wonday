package com.wonday.wonbankapi.onewon.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

@Component
public class OneWonCodeCrypto {

	private static final String ALGORITHM = "HmacSHA256";
	private static final String FORMAT_VERSION = "wonbank:one-won-code:v1";

	private final SecretKeySpec hmacKey;

	public OneWonCodeCrypto(@Value("${wonbank.one-won.code-hmac-key}") String keyBase64) {
		this.hmacKey = new SecretKeySpec(decodeKey(keyBase64), ALGORITHM);
	}

	public String fingerprint(String verificationRef, ClientService clientService, String externalMemberId,
		Long accountId, String code) {
		if (verificationRef == null) {
			throw new IllegalArgumentException("인증 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(verificationRef).toString();

		if (!canonicalRef.equalsIgnoreCase(verificationRef)) {
			throw new IllegalArgumentException("인증 참조값은 UUID 형식이어야 합니다.");
		}

		if (clientService != ClientService.FARM && clientService != ClientService.INSURANCE) {
			throw new IllegalArgumentException("농업 또는 보험 서비스만 사용할 수 있습니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("유효한 외부 회원 ID가 필요합니다.");
		}

		if (accountId == null || accountId <= 0) {
			throw new IllegalArgumentException("유효한 계좌 ID가 필요합니다.");
		}

		if (code == null || !code.matches("[0-9]{6}")) {
			throw new IllegalArgumentException("인증번호는 숫자 6자리여야 합니다.");
		}

		try {
			Mac mac = Mac.getInstance(ALGORITHM);
			mac.init(hmacKey);

			updateField(mac, FORMAT_VERSION);
			updateField(mac, canonicalRef);
			updateField(mac, clientService.name());
			updateField(mac, externalMemberId);
			updateField(mac, accountId.toString());
			updateField(mac, code);

			return HexFormat.of().formatHex(mac.doFinal());
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("1원 인증번호 검증값을 계산하지 못했습니다.", exception);
		}
	}

	private void updateField(Mac mac, String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);

		byte[] length = ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array();

		mac.update(length);
		mac.update(bytes);
	}

	private static byte[] decodeKey(String encoded) {
		if (encoded == null || encoded.isBlank()) {
			throw invalidKey();
		}

		byte[] decoded;

		try {
			decoded = Base64.getDecoder().decode(encoded);
		} catch (IllegalArgumentException exception) {
			throw invalidKey();
		}

		if (decoded.length != 32) {
			throw invalidKey();
		}

		return decoded;
	}

	private static IllegalStateException invalidKey() {
		return new IllegalStateException("WONBANK_ONE_WON_CODE_HMAC_KEY에 " + "32바이트 키의 Base64 값을 설정해야 합니다.");
	}
}