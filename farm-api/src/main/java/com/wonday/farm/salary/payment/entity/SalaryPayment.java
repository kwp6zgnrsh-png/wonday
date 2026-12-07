package com.wonday.farm.salary.payment.entity;

import java.time.LocalDateTime;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.temporal.ChronoUnit;
import java.util.UUID;

/* kwp6zgnrsh */
@Entity
@Table(name = "salary_payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SalaryPayment {

	public enum Status {
		READY, CONFIRMING, PAID
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "work_assignment_id", nullable = false, updatable = false)
	private long workAssignmentId;

	@Column(name = "employer_id", nullable = false, updatable = false)
	private long employerId;

	@Column(name = "worker_id", nullable = false, updatable = false)
	private long workerId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(nullable = false, updatable = false, length = 3)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "work_completed_at_utc", nullable = false, updatable = false)
	private LocalDateTime workCompletedAtUtc;

	@Column(name = "payment_attempt_number", nullable = false)
	private long paymentAttemptNumber;

	@Column(name = "employer_account_ref", length = 36)
	private String employerAccountRef;

	@Column(name = "worker_account_ref", length = 36)
	private String workerAccountRef;

	@Column(name = "employer_grant_ref", length = 36)
	private String employerGrantRef;

	@Column(name = "worker_grant_ref", length = 36)
	private String workerGrantRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "requested_at")
	private LocalDateTime requestedAt;

	@Column(name = "transaction_ref", length = 36)
	private String transactionRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "paid_at")
	private LocalDateTime paidAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "next_attempt_at")
	private LocalDateTime nextAttemptAt;

	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Column(name = "lease_token", length = 36)
	private String leaseToken;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "lease_until")
	private LocalDateTime leaseUntil;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public boolean isAvailableForProcessingAt(LocalDateTime nowUtc) {
		LocalDateTime now = paymentTime(nowUtc);

		if (status == Status.PAID) {
			return false;
		}

		if (nextAttemptAt != null && nextAttemptAt.isAfter(now)) {
			return false;
		}

		return leaseUntil == null || !leaseUntil.isAfter(now);
	}

	public boolean deferReady(String errorCode, LocalDateTime nextAttemptAtUtc, LocalDateTime nowUtc) {
		LocalDateTime now = paymentTime(nowUtc);

		if (status != Status.READY || !isAvailableForProcessingAt(now)) {
			return false;
		}

		if (errorCode == null || !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
			throw new IllegalArgumentException("급여 지급 재시도 오류 코드를 확인해 주세요.");
		}

		LocalDateTime next = paymentTime(nextAttemptAtUtc);

		if (!next.isAfter(now)) {
			throw new IllegalArgumentException("재시도 시각은 현재 시각 이후여야 합니다.");
		}

		this.nextAttemptAt = next;
		this.lastErrorCode = errorCode;
		this.updatedAt = now.isBefore(updatedAt) ? updatedAt : now;

		return true;
	}

	public boolean allowNextAttempt(
		long expectedAttemptNumber,
		String token,
		long nextAttemptNumber,
		LocalDateTime nowUtc
	) {
		LocalDateTime now = paymentTime(nowUtc);

		if (!ownsLease(expectedAttemptNumber, token, now)) {
			return false;
		}

		if (expectedAttemptNumber == Long.MAX_VALUE
			|| nextAttemptNumber != expectedAttemptNumber + 1L) {
			throw new IllegalArgumentException(
				"바로 다음 지급 시도 번호만 허용할 수 있습니다."
			);
		}

		this.paymentAttemptNumber = nextAttemptNumber;
		this.status = Status.READY;

		this.employerAccountRef = null;
		this.workerAccountRef = null;
		this.employerGrantRef = null;
		this.workerGrantRef = null;
		this.requestedAt = null;

		this.nextAttemptAt = now;
		this.lastErrorCode = null;
		this.leaseToken = null;
		this.leaseUntil = null;
		this.updatedAt = now.isBefore(updatedAt) ? updatedAt : now;

		return true;
	}

	public void beginRequest(String employerAccountRef, String workerAccountRef, String employerGrantRef,
		String workerGrantRef, String leaseToken, LocalDateTime nowUtc, LocalDateTime leaseUntilUtc) {
		if (status != Status.READY || requestedAt != null || !isAvailableForProcessingAt(nowUtc)) {
			throw new IllegalStateException("신규 급여 지급을 시작할 수 없는 상태입니다.");
		}

		String employerAccount = paymentUuid(employerAccountRef);
		String workerAccount = paymentUuid(workerAccountRef);
		String employerGrant = paymentUuid(employerGrantRef);
		String workerGrant = paymentUuid(workerGrantRef);
		String token = paymentUuid(leaseToken);

		LocalDateTime now = paymentTime(nowUtc);
		LocalDateTime until = paymentTime(leaseUntilUtc);

		validateLeaseTime(now, until);

		if (employerAccount.equals(workerAccount) || employerGrant.equals(workerGrant)) {
			throw new IllegalArgumentException("급여 출금·수령 계좌와 동의는 서로 달라야 합니다.");
		}

		this.employerAccountRef = employerAccount;
		this.workerAccountRef = workerAccount;
		this.employerGrantRef = employerGrant;
		this.workerGrantRef = workerGrant;
		this.requestedAt = now;
		this.status = Status.CONFIRMING;
		this.leaseToken = token;
		this.leaseUntil = until;
		this.nextAttemptAt = null;
		this.lastErrorCode = null;
		this.updatedAt = now;
	}

	public void claimRecovery(String leaseToken, LocalDateTime nowUtc, LocalDateTime leaseUntilUtc) {
		if (status != Status.CONFIRMING || requestedAt == null || !isAvailableForProcessingAt(nowUtc)) {
			throw new IllegalStateException("급여 지급 결과 확인을 선점할 수 없는 상태입니다.");
		}

		String token = paymentUuid(leaseToken);
		LocalDateTime now = paymentTime(nowUtc);
		LocalDateTime until = paymentTime(leaseUntilUtc);

		validateLeaseTime(now, until);

		if (!until.isAfter(requestedAt)) {
			throw new IllegalArgumentException("선점 만료 시각은 최초 지급 요청 시각 이후여야 합니다.");
		}

		this.leaseToken = token;
		this.leaseUntil = until;
		this.nextAttemptAt = null;
		this.updatedAt = now;
	}

	private void validateLeaseTime(LocalDateTime now, LocalDateTime until) {
		if (now.isBefore(updatedAt) || !until.isAfter(now)) {
			throw new IllegalArgumentException("급여 처리 시각과 선점 만료 시각을 확인해 주세요.");
		}
	}

	private static String paymentUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("계좌·동의 또는 선점 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime paymentTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value).truncatedTo(ChronoUnit.MICROS);

		if (normalized.getYear() < 1000 || normalized.getYear() > 9999) {
			throw new IllegalArgumentException("급여 처리 시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	public static SalaryPayment ready(long workAssignmentId, long employerId, long workerId, long amount,
		LocalDateTime workCompletedAtUtc, LocalDateTime nowUtc) {
		if (workAssignmentId <= 0 || employerId <= 0 || workerId <= 0 || employerId == workerId || amount <= 0
			|| workCompletedAtUtc == null || nowUtc == null || nowUtc.isBefore(workCompletedAtUtc)) {
			throw new IllegalArgumentException("급여 지급 생성 정보를 확인해 주세요.");
		}

		SalaryPayment payment = new SalaryPayment();
		payment.workAssignmentId = workAssignmentId;
		payment.employerId = employerId;
		payment.workerId = workerId;
		payment.amount = amount;
		payment.currency = "KRW";
		payment.status = Status.READY;
		payment.workCompletedAtUtc = workCompletedAtUtc;
		payment.paymentAttemptNumber = 1L;
		payment.createdAt = nowUtc;
		payment.updatedAt = nowUtc;

		return payment;
	}

	public boolean ownsLease(long attemptNumber, String token, LocalDateTime nowUtc) {
		LocalDateTime now = paymentTime(nowUtc);

		return status == Status.CONFIRMING && paymentAttemptNumber == attemptNumber && token != null && Objects.equals(
			leaseToken, token) && leaseUntil != null && leaseUntil.isAfter(now);
	}

	public void completeFromCallback(WonbankSalaryPaymentResult result, LocalDateTime nowUtc) {
		Objects.requireNonNull(result, "급여 지급 완료 결과가 필요합니다.");

		if (status != Status.CONFIRMING && status != Status.PAID) {
			throw new IllegalStateException("지급 요청이 시작되지 않은 급여에 완료 결과를 반영할 수 없습니다.");
		}

		LocalDateTime now = paymentTime(nowUtc);
		LocalDateTime completed = validateCompletedResult(result);
		String completedTransactionRef = paymentUuid(result.transactionRef());

		if (status == Status.PAID) {
			if (!Objects.equals(transactionRef, completedTransactionRef) || !Objects.equals(paidAt, completed)) {
				throw new IllegalStateException("기존 급여 지급 완료 결과와 다릅니다.");
			}

			return;
		}

		this.status = Status.PAID;
		this.transactionRef = completedTransactionRef;
		this.paidAt = completed;
		this.nextAttemptAt = null;
		this.lastErrorCode = null;
		this.leaseToken = null;
		this.leaseUntil = null;
		this.updatedAt = now.isBefore(updatedAt) ? updatedAt : now;
	}

	public boolean completePayment(long attemptNumber, String token, WonbankSalaryPaymentResult result,
		LocalDateTime nowUtc) {
		Objects.requireNonNull(result, "급여 지급 완료 결과가 필요합니다.");

		LocalDateTime now = paymentTime(nowUtc);

		if (paymentAttemptNumber != attemptNumber) {
			return false;
		}

		if (status != Status.PAID && !ownsLease(attemptNumber, token, now)) {
			return false;
		}

		completeFromCallback(result, now);
		return true;
	}

	public boolean deferConfirmation(long attemptNumber, String token, String errorCode, LocalDateTime nextAttemptAtUtc,
		LocalDateTime nowUtc) {
		LocalDateTime now = paymentTime(nowUtc);

		if (!ownsLease(attemptNumber, token, now)) {
			return false;
		}

		if (errorCode == null || !errorCode.matches("[A-Z][A-Z0-9_]{0,63}")) {
			throw new IllegalArgumentException("급여 재확인 오류 코드를 확인해 주세요.");
		}

		LocalDateTime next = paymentTime(nextAttemptAtUtc);

		if (!next.isAfter(now)) {
			throw new IllegalArgumentException("재확인 예정 시각은 현재 시각 이후여야 합니다.");
		}

		this.nextAttemptAt = next;
		this.lastErrorCode = errorCode;
		this.leaseToken = null;
		this.leaseUntil = null;
		this.updatedAt = now.isBefore(updatedAt) ? updatedAt : now;

		return true;
	}

	private LocalDateTime validateCompletedResult(
		com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult result) {
		if (result.workAssignmentId() != workAssignmentId || result.amount() != amount || !Objects.equals(currency,
			result.currency()) || !Objects.equals(employerAccountRef, paymentUuid(result.employerAccountRef()))
			|| !Objects.equals(workerAccountRef, paymentUuid(result.workerAccountRef()))) {
			throw new IllegalArgumentException("급여 지급 완료 결과가 저장된 요청과 다릅니다.");
		}

		paymentUuid(result.transactionRef());

		if (result.completedAt() == null || result.completedAt().getNano() % 1000 != 0) {
			throw new IllegalArgumentException("급여 지급 완료 시각을 확인해 주세요.");
		}

		return paymentTime(result.completedAt().withOffsetSameInstant(java.time.ZoneOffset.UTC).toLocalDateTime());
	}

	public boolean matchesSource(long workAssignmentId, long employerId, long workerId, long amount,
		LocalDateTime workCompletedAtUtc) {
		return this.workAssignmentId == workAssignmentId && this.employerId == employerId && this.workerId == workerId
			&& this.amount == amount && Objects.equals(this.workCompletedAtUtc, workCompletedAtUtc);
	}
}