package com.wonday.wonbankapi.payout.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "claim_payout_control")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClaimPayoutControl {

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "payout_id", nullable = false, updatable = false)
	private long payoutId;

	@Column(name = "external_member_id", nullable = false, length = 100, updatable = false)
	private String externalMemberId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(name = "attempt_number", nullable = false)
	private long attemptNumber;

	@Nullable
	@Column(name = "grant_ref", length = 36, columnDefinition = "char(36)")
	private String grantRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public static ClaimPayoutControl create(long payoutId, String externalMemberId, long amount, LocalDateTime nowUtc) {
		if (payoutId <= 0 || amount <= 0) {
			throw new IllegalArgumentException("유효한 보험금 지급 ID와 금액이 필요합니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {

			throw new IllegalArgumentException("공백 없는 외부 회원 ID가 필요합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		ClaimPayoutControl control = new ClaimPayoutControl();

		control.payoutId = payoutId;
		control.externalMemberId = externalMemberId;
		control.amount = amount;
		control.attemptNumber = 1L;
		control.createdAt = now;
		control.updatedAt = now;

		return control;
	}

	public void bindAttempt(long requestedAttemptNumber, String requestedMemberId, long requestedAmount,
		String requestedGrantRef, LocalDateTime nowUtc) {
		validateOwnerAndAmount(requestedMemberId, requestedAmount);

		String normalizedGrant = normalizeUuid(requestedGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (requestedAttemptNumber != attemptNumber) {
			throw new IllegalStateException("현재 허용되지 않은 보험금 지급 시도입니다.");
		}

		if (grantRef != null) {
			if (!grantRef.equals(normalizedGrant)) {
				throw new IllegalStateException("같은 지급 시도에서 수령 동의를 변경할 수 없습니다.");
			}

			// 같은 시도·같은 동의의 재전송은 변경 없이 허용한다.
			return;
		}

		grantRef = normalizedGrant;
		touch(now);
	}

	// 서비스가 제어 행을 잠그고 기존 거래가 없음을 확인한 뒤 호출한다.
	public long blockAttemptAndAdvance(long expectedAttemptNumber, String requestedMemberId, long requestedAmount,
		String expectedGrantRef, LocalDateTime nowUtc) {
		validateOwnerAndAmount(requestedMemberId, requestedAmount);

		String normalizedGrant = normalizeUuid(expectedGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (expectedAttemptNumber <= 0 || expectedAttemptNumber > attemptNumber) {

			throw new IllegalStateException("차단할 수 없는 보험금 지급 시도 번호입니다.");
		}

		if (expectedAttemptNumber < attemptNumber) {
			// 이미 차단한 시도의 정리 요청 재전송이다.
			// 현재 시도와 동의는 변경하지 않는다.
			return attemptNumber;
		}

		if (grantRef != null && !grantRef.equals(normalizedGrant)) {
			throw new IllegalStateException("차단하려는 지급 시도의 수령 동의가 다릅니다.");
		}

		long nextAttemptNumber = Math.incrementExact(attemptNumber);

		attemptNumber = nextAttemptNumber;
		grantRef = null;

		touch(now);

		return nextAttemptNumber;
	}

	private void validateOwnerAndAmount(String requestedMemberId, long requestedAmount) {
		if (!externalMemberId.equals(requestedMemberId) || amount != requestedAmount) {

			throw new IllegalArgumentException("기존 지급 요청의 회원 또는 금액과 다릅니다.");
		}
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("수령 동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("수령 동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.isBefore(MYSQL_MIN) || normalized.isAfter(MYSQL_MAX)) {

			throw new IllegalArgumentException("시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	private void touch(LocalDateTime nowUtc) {
		if (nowUtc.isAfter(updatedAt)) {
			updatedAt = nowUtc;
		}
	}

	@Override
	public String toString() {
		return "ClaimPayoutControl[REDACTED]";
	}
}