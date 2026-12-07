package com.wonday.farm.banking.onewon.dto;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankOneWonConfirmResponse(String verificationRef, String status, long linkId, String accountRef,
										   OffsetDateTime verifiedAt) {

	public WonbankOneWonConfirmResponse {
		verificationRef = canonicalUuid(verificationRef);
		accountRef = canonicalUuid(accountRef);

		if (!"VERIFIED".equals(status)) {
			throw new IllegalArgumentException("인증 완료 응답 상태가 올바르지 않습니다.");
		}

		if (linkId <= 0) {
			throw new IllegalArgumentException("원뱅킹 회원 연결 ID가 필요합니다.");
		}

		Objects.requireNonNull(verifiedAt, "인증 완료 시각이 필요합니다.");
	}

	private static String canonicalUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("원뱅킹 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("원뱅킹 참조값이 올바르지 않습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankOneWonConfirmResponse[REDACTED]";
	}
}