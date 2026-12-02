package com.wonday.wonbankapi.onewon.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;

public record OneWonStartResponse(String verificationRef, Status status, OffsetDateTime createdAt,
								  OffsetDateTime expiresAt) {

	public static OneWonStartResponse from(OneWonVerification verification) {
		Objects.requireNonNull(verification, "인증 요청이 필요합니다.");

		if (verification.getStatus() != Status.PENDING) {
			throw new IllegalStateException("대기 상태의 인증 요청만 시작 응답으로 반환할 수 있습니다.");
		}

		return new OneWonStartResponse(verification.getVerificationRef(), verification.getStatus(),
			verification.getCreatedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)),
			verification.getExpiresAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}
}