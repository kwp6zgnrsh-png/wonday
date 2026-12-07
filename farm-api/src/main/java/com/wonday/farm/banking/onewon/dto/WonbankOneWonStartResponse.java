package com.wonday.farm.banking.onewon.dto;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/* kwp6zgnrsh */
public record WonbankOneWonStartResponse(String verificationRef, String status, OffsetDateTime createdAt,
										 OffsetDateTime expiresAt) {

	public WonbankOneWonStartResponse {
		Objects.requireNonNull(verificationRef, "인증 참조값이 필요합니다.");

		String normalized = UUID.fromString(verificationRef).toString();

		if (!normalized.equalsIgnoreCase(verificationRef)) {
			throw new IllegalArgumentException("인증 참조값이 올바르지 않습니다.");
		}

		verificationRef = normalized;

		if (!"PENDING".equals(status)) {
			throw new IllegalArgumentException("인증 시작 응답 상태가 올바르지 않습니다.");
		}

		Objects.requireNonNull(createdAt, "인증 생성 시각이 필요합니다.");
		Objects.requireNonNull(expiresAt, "인증 만료 시각이 필요합니다.");

		if (!expiresAt.isAfter(createdAt)) {
			throw new IllegalArgumentException("인증 만료 시각은 생성 시각보다 늦어야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankOneWonStartResponse[REDACTED]";
	}
}