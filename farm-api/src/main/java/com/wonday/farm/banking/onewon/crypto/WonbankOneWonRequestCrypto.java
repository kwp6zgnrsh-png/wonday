package com.wonday.farm.banking.onewon.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankOneWonRequestCrypto {

	private static final int NONCE_BYTES = 12;
	private static final int TAG_BITS = 128;
	private static final int MAX_CIPHERTEXT_LENGTH = 16_384;

	private final SecureRandom random = new SecureRandom();

	private final @Nullable SecretKeySpec key;
	private final ObjectMapper objectMapper;
	private final ObjectReader requestReader;

	public WonbankOneWonRequestCrypto(WonbankProperties properties,
		@Value("${farm.identity.encryption-key:}") String encodedKey, ObjectMapper objectMapper) {
		this.key = decodeKey(encodedKey);
		this.objectMapper = objectMapper;
		this.requestReader = objectMapper.readerFor(WonbankOneWonStartRequest.class)
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

		if (properties.enabled() && key == null) {
			throw new IllegalArgumentException("원뱅킹 연동에 사용할 농업 식별정보 암호화 키를 확인해 주세요.");
		}
	}

	public String encrypt(long memberId, String requestRef, WonbankOneWonStartRequest request) {
		Objects.requireNonNull(request, "인증 요청이 필요합니다.");

		if (!Long.toString(memberId).equals(request.externalMemberId())) {
			throw new IllegalArgumentException("인증 요청과 스냅샷 소유 회원이 다릅니다.");
		}

		byte[] aad = aad(memberId, requestRef);
		byte[] plaintext = null;

		try {
			plaintext = objectMapper.writeValueAsBytes(request);

			byte[] nonce = new byte[NONCE_BYTES];
			random.nextBytes(nonce);

			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

			cipher.init(Cipher.ENCRYPT_MODE, requireKey(), new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(aad);

			byte[] encrypted = cipher.doFinal(plaintext);
			byte[] packed = new byte[nonce.length + encrypted.length];

			System.arraycopy(nonce, 0, packed, 0, nonce.length);
			System.arraycopy(encrypted, 0, packed, nonce.length, encrypted.length);

			String result = "v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(packed);

			if (result.length() > MAX_CIPHERTEXT_LENGTH) {
				throw unavailable();
			}

			return result;
		} catch (GeneralSecurityException | JacksonException exception) {
			throw unavailable();
		} finally {
			if (plaintext != null) {
				Arrays.fill(plaintext, (byte)0);
			}
		}
	}

	public WonbankOneWonStartRequest decrypt(long memberId, String requestRef, String ciphertext) {
		if (ciphertext == null || !ciphertext.startsWith("v1:") || ciphertext.length() > MAX_CIPHERTEXT_LENGTH) {

			throw unavailable();
		}

		byte[] aad = aad(memberId, requestRef);
		byte[] plaintext = null;

		try {
			byte[] packed = Base64.getUrlDecoder().decode(ciphertext.substring(3));

			if (packed.length <= NONCE_BYTES + TAG_BITS / 8) {
				throw unavailable();
			}

			byte[] nonce = Arrays.copyOf(packed, NONCE_BYTES);

			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

			cipher.init(Cipher.DECRYPT_MODE, requireKey(), new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(aad);

			plaintext = cipher.doFinal(packed, NONCE_BYTES, packed.length - NONCE_BYTES);

			WonbankOneWonStartRequest request = requestReader.readValue(plaintext);

			if (request == null || !Long.toString(memberId).equals(request.externalMemberId())) {

				throw unavailable();
			}

			return request;
		} catch (GeneralSecurityException | JacksonException | IllegalArgumentException exception) {
			throw unavailable();
		} finally {
			if (plaintext != null) {
				Arrays.fill(plaintext, (byte)0);
			}
		}
	}

	private static byte[] aad(long memberId, String requestRef) {
		if (memberId <= 0 || requestRef == null) {
			throw new IllegalArgumentException("스냅샷 소유 회원과 요청 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(requestRef).toString();

		if (!normalized.equalsIgnoreCase(requestRef)) {
			throw new IllegalArgumentException("요청 참조값이 올바르지 않습니다.");
		}

		return ("farm:wonbank:one-won-request:v1:" + memberId + ":" + normalized).getBytes(StandardCharsets.US_ASCII);
	}

	private SecretKeySpec requireKey() {
		SecretKeySpec configured = key;

		if (configured == null) {
			throw unavailable();
		}

		return configured;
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

			return new SecretKeySpec(decoded, "AES");
		} catch (IllegalArgumentException exception) {
			return null;
		} finally {
			if (decoded != null) {
				Arrays.fill(decoded, (byte)0);
			}
		}
	}

	private static IllegalStateException unavailable() {
		return new IllegalStateException("암호화된 원뱅킹 인증 요청을 처리하지 못했습니다.");
	}
}