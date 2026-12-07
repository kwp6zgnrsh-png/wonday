package com.wonday.wonbankapi.salary.entity;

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

/* kwp6zgnrsh */
@Entity
@Table(name = "salary_payment_control")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalaryPaymentControl {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "work_assignment_id", nullable = false, updatable = false)
	private long workAssignmentId;

	@Column(name = "employer_external_member_id", nullable = false, updatable = false, length = 100)
	private String employerExternalMemberId;

	@Column(name = "worker_external_member_id", nullable = false, updatable = false, length = 100)
	private String workerExternalMemberId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(name = "attempt_number", nullable = false)
	private long attemptNumber;

	@Nullable
	@Column(name = "employer_grant_ref", length = 36, columnDefinition = "char(36)")
	private String employerGrantRef;

	@Nullable
	@Column(name = "worker_grant_ref", length = 36, columnDefinition = "char(36)")
	private String workerGrantRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public static SalaryPaymentControl create(long workAssignmentId, String employerExternalMemberId,
		String workerExternalMemberId, long amount, LocalDateTime nowUtc) {
		if (workAssignmentId <= 0 || amount <= 0) {
			throw new IllegalArgumentException("유효한 근로배정 ID와 금액이 필요합니다.");
		}

		validateMemberId(employerExternalMemberId);
		validateMemberId(workerExternalMemberId);

		if (employerExternalMemberId.equals(workerExternalMemberId)) {
			throw new IllegalArgumentException("고용주와 근로자는 서로 달라야 합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		SalaryPaymentControl control = new SalaryPaymentControl();
		control.workAssignmentId = workAssignmentId;
		control.employerExternalMemberId = employerExternalMemberId;
		control.workerExternalMemberId = workerExternalMemberId;
		control.amount = amount;
		control.attemptNumber = 1L;
		control.createdAt = now;
		control.updatedAt = now;

		return control;
	}

	public void bindAttempt(long requestedAttemptNumber, String requestedEmployerId, String requestedWorkerId,
		long requestedAmount, String requestedEmployerGrantRef, String requestedWorkerGrantRef, LocalDateTime nowUtc) {
		validateMembersAndAmount(requestedEmployerId, requestedWorkerId, requestedAmount);

		String employerGrant = normalizeUuid(requestedEmployerGrantRef);
		String workerGrant = normalizeUuid(requestedWorkerGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (employerGrant.equals(workerGrant)) {
			throw new IllegalArgumentException("출금 동의와 수령 동의는 서로 달라야 합니다.");
		}

		if (requestedAttemptNumber != attemptNumber) {
			throw new IllegalStateException("현재 허용되지 않은 급여 지급 시도입니다.");
		}

		if (employerGrantRef != null || workerGrantRef != null) {
			if (!Objects.equals(employerGrantRef, employerGrant) || !Objects.equals(workerGrantRef, workerGrant)) {
				throw new IllegalStateException("같은 지급 시도에서 동의를 변경할 수 없습니다.");
			}

			return;
		}

		employerGrantRef = employerGrant;
		workerGrantRef = workerGrant;
		touch(now);
	}

	// 서비스가 제어 행을 잠그고 기존 성공 거래가 없음을 확인한 뒤 호출한다.
	public long blockAttemptAndAdvance(long expectedAttemptNumber, String requestedEmployerId, String requestedWorkerId,
		long requestedAmount, String expectedEmployerGrantRef, String expectedWorkerGrantRef, LocalDateTime nowUtc) {
		validateMembersAndAmount(requestedEmployerId, requestedWorkerId, requestedAmount);

		String employerGrant = normalizeUuid(expectedEmployerGrantRef);
		String workerGrant = normalizeUuid(expectedWorkerGrantRef);
		LocalDateTime now = normalizeTime(nowUtc);

		if (employerGrant.equals(workerGrant)) {
			throw new IllegalArgumentException("출금 동의와 수령 동의는 서로 달라야 합니다.");
		}

		if (expectedAttemptNumber <= 0 || expectedAttemptNumber > attemptNumber) {
			throw new IllegalStateException("차단할 수 없는 급여 지급 시도 번호입니다.");
		}

		if (expectedAttemptNumber < attemptNumber) {
			// 이미 차단된 이전 시도의 정리 요청이다.
			// 현재 시도의 동의와 번호는 변경하지 않는다.
			return attemptNumber;
		}

		if ((employerGrantRef != null && !employerGrantRef.equals(employerGrant)) || (workerGrantRef != null
			&& !workerGrantRef.equals(workerGrant))) {
			throw new IllegalStateException("차단하려는 지급 시도의 동의가 다릅니다.");
		}

		long nextAttemptNumber = Math.incrementExact(attemptNumber);

		attemptNumber = nextAttemptNumber;
		employerGrantRef = null;
		workerGrantRef = null;
		touch(now);

		return nextAttemptNumber;
	}

	private void validateMembersAndAmount(String requestedEmployerId, String requestedWorkerId, long requestedAmount) {
		if (!employerExternalMemberId.equals(requestedEmployerId) || !workerExternalMemberId.equals(requestedWorkerId)
			|| amount != requestedAmount) {
			throw new IllegalArgumentException("기존 지급 요청의 고용주·근로자 또는 금액과 다릅니다.");
		}
	}

	private static void validateMemberId(String value) {
		if (value == null || !value.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("공백 없는 외부 회원 ID가 필요합니다.");
		}
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.getYear() < 1000 || normalized.getYear() > 9999) {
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
		return "SalaryPaymentControl[REDACTED]";
	}
}