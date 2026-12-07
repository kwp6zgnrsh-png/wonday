package com.wonday.farm.banking.onewon.dto;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankOneWonRecoveryResponse(String verificationRef, Status status, OffsetDateTime expiresAt,
	@Nullable WonbankOneWonConfirmResponse confirmation) {
	public enum Status { PENDING, VERIFIED, EXPIRED, LOCKED, CANCELLED }

	public WonbankOneWonRecoveryResponse {
		String canonical = UUID.fromString(verificationRef).toString();
		if (!canonical.equalsIgnoreCase(verificationRef)) throw new IllegalArgumentException("인증 참조값이 올바르지 않습니다.");
		verificationRef = canonical;
		Objects.requireNonNull(status);
		Objects.requireNonNull(expiresAt);
		int year = expiresAt.withOffsetSameInstant(java.time.ZoneOffset.UTC).getYear();
		if (year < 1000 || year > 9999 || expiresAt.getNano() % 1000 != 0) {
			throw new IllegalArgumentException("인증 만료 시각이 올바르지 않습니다.");
		}
		if (status == Status.VERIFIED) {
			if (confirmation == null || !verificationRef.equals(confirmation.verificationRef())
				|| confirmation.verifiedAt().getNano() % 1000 != 0
				|| confirmation.verifiedAt().withOffsetSameInstant(java.time.ZoneOffset.UTC).getYear() < 1000
				|| !confirmation.verifiedAt().toInstant().isBefore(expiresAt.toInstant())) {
				throw new IllegalArgumentException("기존 인증 성공 결과가 올바르지 않습니다.");
			}
		} else if (confirmation != null) {
			throw new IllegalArgumentException("미완료 인증에는 성공 결과가 없어야 합니다.");
		}
	}

	@Override
	public String toString() { return "WonbankOneWonRecoveryResponse[REDACTED]"; }
}
