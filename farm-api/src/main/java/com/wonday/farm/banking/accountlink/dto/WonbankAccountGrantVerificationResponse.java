package com.wonday.farm.banking.accountlink.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;

/* kwp6zgnrsh */
public record WonbankAccountGrantVerificationResponse(long linkId, String externalMemberId, String customerRef,
													  String accountRef, String grantRef, Purpose scope,
													  String consentVersion, @Nullable OffsetDateTime expiresAt,
													  OffsetDateTime checkedAt) {

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankAccountGrantVerificationResponse {
		if (linkId <= 0 || externalMemberId == null) {
			throw new IllegalArgumentException("유효한 원뱅킹 회원 연결 정보가 필요합니다.");
		}

		long memberId = Long.parseLong(externalMemberId);

		if (memberId <= 0 || !Long.toString(memberId).equals(externalMemberId)) {

			throw new IllegalArgumentException("농업 회원 ID가 올바르지 않습니다.");
		}

		customerRef = WonbankAccountGrantVerificationRequest.canonicalUuid(customerRef);
		accountRef = WonbankAccountGrantVerificationRequest.canonicalUuid(accountRef);
		grantRef = WonbankAccountGrantVerificationRequest.canonicalUuid(grantRef);

		Objects.requireNonNull(scope, "급여 계좌 목적이 필요합니다.");

		if (!"v1".equals(consentVersion)) {
			throw new IllegalArgumentException("지원하지 않는 계좌 동의 버전입니다.");
		}

		requireStorableTime(checkedAt);

		if (expiresAt != null) {
			requireStorableTime(expiresAt);

			if (!expiresAt.isAfter(checkedAt)) {
				throw new IllegalArgumentException("검증 시점에 유효한 계좌 동의가 필요합니다.");
			}
		}
	}

	private static void requireStorableTime(OffsetDateTime value) {
		if (value == null) {
			throw new IllegalArgumentException("원뱅킹 검증 시각이 필요합니다.");
		}

		LocalDateTime utc = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		if (utc.isBefore(MYSQL_MIN) || utc.isAfter(MYSQL_MAX) || utc.getNano() % 1_000 != 0) {

			throw new IllegalArgumentException("원뱅킹 응답 시각을 DB에 저장할 수 없습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankAccountGrantVerificationResponse[REDACTED]";
	}
}