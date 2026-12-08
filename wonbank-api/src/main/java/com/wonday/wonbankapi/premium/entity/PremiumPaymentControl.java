package com.wonday.wonbankapi.premium.entity;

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
@Table(name = "premium_payment_control")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PremiumPaymentControl {

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "contract_id", nullable = false, updatable = false)
	private long contractId;

	@Column(name = "installment_number", nullable = false, updatable = false)
	private long installmentNumber;

	@Column(name = "external_member_id", nullable = false, updatable = false, length = 100)
	private String externalMemberId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(name = "honey_amount", nullable = false, updatable = false)
	private long honeyAmount;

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

	public static PremiumPaymentControl create(long contractId, long installmentNumber, String externalMemberId,
		long amount, LocalDateTime nowUtc) {
		return create(contractId, installmentNumber, externalMemberId, amount, nowUtc, 0L);
	}

	public static PremiumPaymentControl create(long contractId, long installmentNumber, String externalMemberId,
		long amount, LocalDateTime nowUtc, long honeyAmount) {
		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("사용 꿀머니는 보험료 범위 안이어야 합니다.");
		}
		if (contractId <= 0 || installmentNumber <= 0) {
			throw new IllegalArgumentException("보험 계약 ID와 납부 회차는 양수여야 합니다.");
		}

		validateMemberId(externalMemberId);

		if (amount <= 0) {
			throw new IllegalArgumentException("보험료는 0보다 커야 합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		PremiumPaymentControl control = new PremiumPaymentControl();

		control.contractId = contractId;
		control.installmentNumber = installmentNumber;
		control.externalMemberId = externalMemberId;
		control.amount = amount;
		control.honeyAmount = honeyAmount;
		control.attemptNumber = 1L;
		control.createdAt = now;
		control.updatedAt = now;

		return control;
	}

	public void bindAttempt(long requestedAttemptNumber, String requestedMemberId, long requestedAmount,
		String requestedGrantRef, LocalDateTime nowUtc) {
		validateRequestOwnerAndAmount(requestedMemberId, requestedAmount);

		String normalizedGrantRef = normalizeUuid(requestedGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (requestedAttemptNumber != attemptNumber) {
			throw new IllegalStateException("현재 허용되지 않는 보험료 출금 시도입니다.");
		}

		if (grantRef != null) {
			if (!grantRef.equals(normalizedGrantRef)) {
				throw new IllegalStateException("같은 출금 시도에서 동의를 변경할 수 없습니다.");
			}

			// 같은 시도와 같은 동의의 재전송은 허용한다.
			return;
		}

		grantRef = normalizedGrantRef;

		touch(now);
	}

	/**
	 * 서비스가 이 행을 잠근 상태에서 기존 금융거래를 확인한 후 호출한다.
	 * 이미 성공한 거래가 있거나 결과가 확정되지 않은 거래가 있으면
	 * 이 메서드로 다음 시도를 허용하면 안 된다.
	 */
	public long blockAttemptAndAdvance(long expectedAttemptNumber, String requestedMemberId, long requestedAmount,
		String expectedGrantRef, LocalDateTime nowUtc) {
		validateRequestOwnerAndAmount(requestedMemberId, requestedAmount);

		String normalizedGrantRef = normalizeUuid(expectedGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (expectedAttemptNumber <= 0) {
			throw new IllegalArgumentException("출금 시도 번호는 양수여야 합니다.");
		}

		if (expectedAttemptNumber > attemptNumber) {
			throw new IllegalStateException("아직 허용하지 않은 출금 시도를 차단할 수 없습니다.");
		}

		if (expectedAttemptNumber < attemptNumber) {
			// 이미 차단한 시도의 정리 요청이 반복된 경우.
			// 현재 시도와 동의는 변경하지 않는다.
			return attemptNumber;
		}

		if (grantRef != null && !grantRef.equals(normalizedGrantRef)) {
			throw new IllegalStateException("차단하려는 출금 시도의 동의가 일치하지 않습니다.");
		}

		long nextAttemptNumber = Math.incrementExact(attemptNumber);

		attemptNumber = nextAttemptNumber;

		// 새 시도의 동의는 이후 새 출금 요청에서 연결한다.
		grantRef = null;

		touch(now);

		return attemptNumber;
	}

	private void validateRequestOwnerAndAmount(String requestedMemberId, long requestedAmount) {
		if (!externalMemberId.equals(requestedMemberId) || amount != requestedAmount) {
			throw new IllegalArgumentException("기존 보험료 요청의 회원 또는 금액과 다릅니다.");
		}
	}

	private static void validateMemberId(String value) {
		if (value == null || !value.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("출금 동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("출금 동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "처리 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.isBefore(MYSQL_MIN) || normalized.isAfter(MYSQL_MAX)) {
			throw new IllegalArgumentException("처리 시각이 DB 저장 범위를 벗어났습니다.");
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
		return "PremiumPaymentControl[REDACTED]";
	}
}