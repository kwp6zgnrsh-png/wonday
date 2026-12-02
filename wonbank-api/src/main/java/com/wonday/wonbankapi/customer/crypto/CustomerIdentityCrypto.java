package com.wonday.wonbankapi.customer.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;

@Component
public class CustomerIdentityCrypto {

	private static final int KEY_BYTES = 32;
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;

	private final SecureRandom random = new SecureRandom();

	private final SecretKeySpec encryptionKey;
	private final SecretKeySpec hmacKey;

	public CustomerIdentityCrypto(@Value("${wonbank.customer-identity.encryption-key}") String encryptionKeyBase64,

		@Value("${wonbank.customer-identity.hmac-key}") String hmacKeyBase64) {
		byte[] encryptionBytes = decodeKey(encryptionKeyBase64, "WONBANK_IDENTITY_ENCRYPTION_KEY");

		byte[] hmacBytes = decodeKey(hmacKeyBase64, "WONBANK_IDENTITY_HMAC_KEY");

		if (Arrays.equals(encryptionBytes, hmacBytes)) {
			throw new IllegalStateException("식별번호 암호화 키와 HMAC 키는 서로 달라야 합니다.");
		}

		this.encryptionKey = new SecretKeySpec(encryptionBytes, "AES");

		this.hmacKey = new SecretKeySpec(hmacBytes, "HmacSHA256");
	}

	public String encrypt(String customerRef, IdentityType identityType, String rawNumber) {
		Objects.requireNonNull(identityType, "식별번호 종류가 필요합니다.");

		String canonicalRef = UUID.fromString(customerRef).toString();
		String number = IdentityNumberNormalizer.normalize(rawNumber);

		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);

		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

			cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));

			String additionalData = "wonbank-customer-identity:v1:" + canonicalRef + ":" + identityType.name();

			cipher.updateAAD(additionalData.getBytes(StandardCharsets.UTF_8));

			byte[] encrypted = cipher.doFinal(number.getBytes(StandardCharsets.UTF_8));

			byte[] payload = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();

			return "v1:" + Base64.getEncoder().encodeToString(payload);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("식별번호를 암호화하지 못했습니다.", exception);
		}
	}

	public String fingerprint(IdentityType identityType, String rawNumber) {
		Objects.requireNonNull(identityType, "식별번호 종류가 필요합니다.");

		String number = IdentityNumberNormalizer.normalize(rawNumber);

		return calculateHmac("wonbank-customer-identity:v1:" + identityType.name() + ":" + number);
	}

	public String hmacKeyVerificationValue() {
		return calculateHmac("wonbank:key-check:customer-identity-hmac:v1");
	}

	private String calculateHmac(String message) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(hmacKey);

			byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));

			return HexFormat.of().formatHex(digest);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("식별번호 HMAC을 계산하지 못했습니다.", exception);
		}
	}

	private static byte[] decodeKey(String encoded, String keyName) {
		if (encoded == null || encoded.isBlank()) {
			throw new IllegalStateException(keyName + " 설정이 필요합니다.");
		}

		byte[] decoded;

		try {
			decoded = Base64.getDecoder().decode(encoded);
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException(keyName + "는 32바이트 키의 Base64 값이어야 합니다.");
		}

		if (decoded.length != KEY_BYTES) {
			throw new IllegalStateException(keyName + "는 32바이트 키의 Base64 값이어야 합니다.");
		}

		return decoded;
	}
}