package com.wonday.wonbankapi.accountverification.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

@Component
public class AccountVerificationFingerprint {

	public static final String OPERATION = "ACCOUNT_VERIFY";

	private static final String FORMAT_VERSION = "wonbank:idempotency:account-verification:v1";

	public String calculate(ClientService clientService, AccountVerificationRequest request) {
		Objects.requireNonNull(clientService, "호출 서비스가 필요합니다.");
		Objects.requireNonNull(request, "계좌 확인 요청이 필요합니다.");

		String externalMemberId = request.externalMemberId();

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		String grantRef = canonicalUuid(request.grantRef());
		String accountRef = canonicalUuid(request.accountRef());

		MessageDigest digest = sha256();

		updateField(digest, FORMAT_VERSION);
		updateField(digest, clientService.name());
		updateField(digest, OPERATION);
		updateField(digest, externalMemberId);
		updateField(digest, grantRef);
		updateField(digest, accountRef);

		return HexFormat.of().formatHex(digest.digest());
	}

	private String canonicalUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("참조값이 필요합니다.");
		}

		String canonical = UUID.fromString(value).toString();

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 하이픈을 포함한 UUID 형식이어야 합니다.");
		}

		return canonical;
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