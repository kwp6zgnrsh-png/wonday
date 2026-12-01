package com.wonday.wonbankapi.account.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class AccountNumberCrypto {

	private static final int KEY_BYTES = 32;
	private static final int IV_BYTES = 12;
	private static final int TAG_BITS = 128;

	private static final Pattern BANK_CODE_PATTERN = Pattern.compile("[0-9]{3}");

	private static final Pattern ACCOUNT_NUMBER_PATTERN = Pattern.compile("(?:1002|1005)[0-9]{9}");

	private final SecureRandom random = new SecureRandom();

	private final SecretKeySpec encryptionKey;
	private final SecretKeySpec hmacKey;

	public AccountNumberCrypto(@Value("${wonbank.account.encryption-key}") String encryptionKeyBase64,

		@Value("${wonbank.account.hmac-key}") String hmacKeyBase64) {
		byte[] encryptionBytes = decodeKey(encryptionKeyBase64, "WONBANK_ACCOUNT_ENCRYPTION_KEY");

		byte[] hmacBytes = decodeKey(hmacKeyBase64, "WONBANK_ACCOUNT_HMAC_KEY");

		if (Arrays.equals(encryptionBytes, hmacBytes)) {
			throw new IllegalStateException("계좌 암호화 키와 HMAC 키는 서로 달라야 합니다.");
		}

		this.encryptionKey = new SecretKeySpec(encryptionBytes, "AES");

		this.hmacKey = new SecretKeySpec(hmacBytes, "HmacSHA256");
	}

	public String encrypt(String bankCode, String accountNumber) {
		validate(bankCode, accountNumber);

		byte[] iv = new byte[IV_BYTES];
		random.nextBytes(iv);

		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

			cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));

			cipher.updateAAD(("wonbank-account:v1:" + bankCode).getBytes(StandardCharsets.UTF_8));

			byte[] encrypted = cipher.doFinal(accountNumber.getBytes(StandardCharsets.UTF_8));

			byte[] payload = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();

			return "v1:" + Base64.getEncoder().encodeToString(payload);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("계좌번호를 암호화하지 못했습니다.", exception);
		}
	}

	public String decrypt(String bankCode, String encodedCiphertext) {
		if (bankCode == null || !BANK_CODE_PATTERN.matcher(bankCode).matches()) {
			throw new IllegalArgumentException("은행 코드는 숫자 3자리여야 합니다.");
		}

		if (encodedCiphertext == null || !encodedCiphertext.startsWith("v1:") || encodedCiphertext.length() > 512) {
			throw new IllegalStateException("지원하지 않는 계좌번호 암호문 형식입니다.");
		}

		try {
			byte[] payload = Base64.getDecoder().decode(encodedCiphertext.substring(3));

			// IV 12바이트 + 계좌번호 13바이트 + 인증 태그 16바이트
			int expectedLength = IV_BYTES + 13 + TAG_BITS / Byte.SIZE;

			if (payload.length != expectedLength) {
				throw new IllegalStateException("계좌번호 암호문 길이가 올바르지 않습니다.");
			}

			byte[] iv = Arrays.copyOfRange(payload, 0, IV_BYTES);

			byte[] encrypted = Arrays.copyOfRange(payload, IV_BYTES, payload.length);

			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

			cipher.init(Cipher.DECRYPT_MODE, encryptionKey, new GCMParameterSpec(TAG_BITS, iv));

			cipher.updateAAD(("wonbank-account:v1:" + bankCode).getBytes(StandardCharsets.UTF_8));

			byte[] decrypted = cipher.doFinal(encrypted);

			String accountNumber = new String(decrypted, StandardCharsets.UTF_8);

			validate(bankCode, accountNumber);

			return accountNumber;
		} catch (GeneralSecurityException | IllegalArgumentException exception) {
			throw new IllegalStateException("기존 계좌번호를 복호화하지 못했습니다. " + "암호화 키와 저장 데이터를 확인해 주세요.", exception);
		}
	}

	public String fingerprint(String bankCode, String accountNumber) {
		validate(bankCode, accountNumber);

		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(hmacKey);

			byte[] digest = mac.doFinal(
				("wonbank-account:v1:" + bankCode + ":" + accountNumber).getBytes(StandardCharsets.UTF_8));

			return HexFormat.of().formatHex(digest);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("계좌번호 검색값을 생성하지 못했습니다.", exception);
		}
	}

	public String hmacKeyVerificationValue() {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(hmacKey);

			byte[] digest = mac.doFinal("wonbank:key-check:account-number-hmac:v1".getBytes(StandardCharsets.UTF_8));

			return HexFormat.of().formatHex(digest);
		} catch (GeneralSecurityException exception) {
			throw new IllegalStateException("계좌 HMAC 키 검증값을 생성하지 못했습니다.", exception);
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

	private static void validate(String bankCode, String accountNumber) {
		if (bankCode == null || !BANK_CODE_PATTERN.matcher(bankCode).matches()) {
			throw new IllegalArgumentException("은행 코드는 숫자 3자리여야 합니다.");
		}

		if (accountNumber == null || !ACCOUNT_NUMBER_PATTERN.matcher(accountNumber).matches()) {
			throw new IllegalArgumentException("계좌번호는 1002 또는 1005로 시작하는 숫자 13자리여야 합니다.");
		}
	}
}