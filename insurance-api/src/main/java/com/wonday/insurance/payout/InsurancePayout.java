package com.wonday.insurance.payout;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import com.wonday.insurance.banking.WonbankClaimPayoutResponse;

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

/* kwp6zgnrsh */
@Entity
@Table(name = "insurance_payout")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class InsurancePayout {

	/* kwp6zgnrsh */
	enum Status {
		READY, CONFIRMING, PAID
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "claim_case_id", nullable = false, updatable = false)
	private long claimCaseId;

	@Column(name = "approved_assessment_id", nullable = false, updatable = false)
	private long approvedAssessmentId;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(nullable = false, length = 3, updatable = false)
	private String currency;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private Status status;

	@Column(name = "payment_attempt_number", nullable = false)
	private long paymentAttemptNumber = 1L;

	@Nullable
	@Column(name = "external_member_id", length = 19)
	private String externalMemberId;

	@Nullable
	@Column(name = "destination_account_ref", length = 36)
	private String destinationAccountRef;

	@Nullable
	@Column(name = "grant_ref", length = 36)
	private String grantRef;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "requested_at")
	private LocalDateTime requestedAt;

	@Nullable
	@Column(name = "transaction_ref", length = 36)
	private String transactionRef;

	@Nullable
	@Column(name = "insurer_account_ref", length = 36)
	private String insurerAccountRef;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "paid_at")
	private LocalDateTime paidAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "next_attempt_at")
	private LocalDateTime nextAttemptAt;

	@Nullable
	@Column(name = "last_error_code", length = 64)
	private String lastErrorCode;

	@Nullable
	@Column(name = "lease_token", length = 36)
	private String leaseToken;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "lease_until")
	private LocalDateTime leaseUntil;

	@Version
	@Column(nullable = false)
	private long version;

	static InsurancePayout create(long claimCaseId, long approvedAssessmentId, long amount) {
		if (claimCaseId <= 0 || approvedAssessmentId <= 0 || amount <= 0) {
			throw new IllegalArgumentException("유효한 청구·승인 평가·지급 금액이 필요합니다.");
		}

		InsurancePayout payout = new InsurancePayout();

		payout.claimCaseId = claimCaseId;
		payout.approvedAssessmentId = approvedAssessmentId;
		payout.amount = amount;
		payout.currency = "KRW";
		payout.status = Status.READY;

		return payout;
	}

	// 원뱅킹에서 이전 시도가 차단됐음을 확인한 경로에서만 호출한다.
	void allowNextPaymentAttempt(
		String workerLeaseToken,
		long expectedAttemptNumber,
		long nextAttemptNumber,
		LocalDateTime nowUtc
	) {
		LocalDateTime now = normalizeTime(nowUtc);

		requireLeaseOwner(workerLeaseToken, now);
		requireRequestSnapshot();

		if (paymentAttemptNumber != expectedAttemptNumber
			|| expectedAttemptNumber == Long.MAX_VALUE
			|| nextAttemptNumber != expectedAttemptNumber + 1L) {

			throw new IllegalArgumentException(
				"원뱅킹이 허용한 다음 지급 시도 번호가 일치하지 않습니다."
			);
		}

		if (transactionRef != null || insurerAccountRef != null || paidAt != null) {
			throw new IllegalStateException(
				"성공 결과가 있는 지급 건은 새 시도로 전환할 수 없습니다."
			);
		}

		// 지급 ID와 승인 근거·금액은 유지한다.
		paymentAttemptNumber = nextAttemptNumber;
		status = Status.READY;

		// 이전 요청은 차단됐으므로 다음 준비 단계에서 현재 설정을 다시 읽는다.
		externalMemberId = null;
		destinationAccountRef = null;
		grantRef = null;
		requestedAt = null;

		leaseToken = null;
		leaseUntil = null;
		nextAttemptAt = null;
		lastErrorCode = null;
	}

	void startPayment(String externalMemberId, String destinationAccountRef, String grantRef, String workerLeaseToken,
		LocalDateTime leaseUntilUtc, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.READY) {
			throw new IllegalStateException("새 지급을 시작할 수 없는 상태입니다.");
		}

		if (this.externalMemberId != null || this.destinationAccountRef != null || this.grantRef != null
			|| requestedAt != null || transactionRef != null || insurerAccountRef != null || paidAt != null
			|| leaseToken != null || leaseUntil != null) {

			throw new IllegalStateException("기존 지급 요청이나 결과가 있는 지급 건입니다.");
		}

		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			throw new IllegalStateException("아직 지급을 시작할 시각이 아닙니다.");
		}

		String memberId = normalizeMemberId(externalMemberId);
		String accountRef = normalizeUuid(destinationAccountRef);
		String normalizedGrantRef = normalizeUuid(grantRef);
		String token = normalizeUuid(workerLeaseToken);
		LocalDateTime until = normalizeTime(leaseUntilUtc);

		requireFuture(until, now);

		// 모든 검증이 끝난 뒤 요청 정보와 선점을 함께 저장한다.
		this.externalMemberId = memberId;
		this.destinationAccountRef = accountRef;
		this.grantRef = normalizedGrantRef;
		this.requestedAt = now;
		this.status = Status.CONFIRMING;
		this.leaseToken = token;
		this.leaseUntil = until;
		this.nextAttemptAt = null;
		this.lastErrorCode = null;
	}

	void claimForRecovery(String newLeaseToken, LocalDateTime newLeaseUntilUtc, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.CONFIRMING) {
			throw new IllegalStateException("결과 확인이 필요한 지급 건만 복구할 수 있습니다.");
		}

		requireRequestSnapshot();

		if (leaseUntil != null && now.isBefore(leaseUntil)) {
			throw new IllegalStateException("다른 작업자가 처리 중인 지급 건입니다.");
		}

		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			throw new IllegalStateException("아직 결과를 재확인할 시각이 아닙니다.");
		}

		String token = normalizeUuid(newLeaseToken);
		LocalDateTime until = normalizeTime(newLeaseUntilUtc);

		requireFuture(until, now);

		if (token.equals(leaseToken)) {
			throw new IllegalArgumentException("인계할 때는 새로운 선점 토큰이 필요합니다.");
		}

		// 최초 요청의 회원·계좌·동의·요청 시각은 변경하지 않는다.
		leaseToken = token;
		leaseUntil = until;
		nextAttemptAt = null;
	}

	void deferConfirmation(String workerLeaseToken, String errorCode, LocalDateTime nextAttemptAtUtc,
		LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		requireLeaseOwner(workerLeaseToken, now);

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 재확인 사유 코드가 필요합니다.");
		}

		LocalDateTime next = normalizeTime(nextAttemptAtUtc);

		requireFuture(next, now);

		// 결과 불명이므로 CONFIRMING과 최초 요청 정보를 유지한다.
		nextAttemptAt = next;
		lastErrorCode = errorCode;
		leaseToken = null;
		leaseUntil = null;
	}

	void completePayment(String workerLeaseToken, WonbankClaimPayoutResponse response, LocalDateTime nowUtc) {
		Objects.requireNonNull(response, "지급 완료 결과가 필요합니다.");

		LocalDateTime now = normalizeTime(nowUtc);

		validateResponse(response);

		if (status != Status.PAID) {
			requireLeaseOwner(workerLeaseToken, now);
		}

		storeSuccess(response);
	}

	// 인증된 원뱅킹 콜백을 처리하는 경로에서만 사용한다.
	void completeFromCallback(WonbankClaimPayoutResponse response) {
		Objects.requireNonNull(response, "지급 완료 결과가 필요합니다.");

		if (status != Status.CONFIRMING && status != Status.PAID) {
			throw new IllegalStateException("지급 요청이 저장된 건만 콜백으로 완료할 수 있습니다.");
		}

		validateResponse(response);
		storeSuccess(response);
	}

	private void storeSuccess(WonbankClaimPayoutResponse response) {
		LocalDateTime completed = normalizeTime(
			response.completedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());

		if (status == Status.PAID) {
			if (!response.transactionRef().equals(transactionRef) || !response.insurerAccountRef()
				.equals(insurerAccountRef) || !completed.equals(paidAt)) {

				throw new IllegalStateException("이미 저장된 지급 완료 결과와 다릅니다.");
			}

			return;
		}

		transactionRef = response.transactionRef();
		insurerAccountRef = response.insurerAccountRef();
		paidAt = completed;
		status = Status.PAID;

		leaseToken = null;
		leaseUntil = null;
		nextAttemptAt = null;
		lastErrorCode = null;
	}

	void deferPaymentStart(String errorCode, LocalDateTime nextAttemptAtUtc, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);
		LocalDateTime next = normalizeTime(nextAttemptAtUtc);

		if (status != Status.READY) {
			throw new IllegalStateException("지급 요청 전 상태만 신규 지급을 재예약할 수 있습니다.");
		}

		if (externalMemberId != null || destinationAccountRef != null || grantRef != null || requestedAt != null
			|| transactionRef != null || insurerAccountRef != null || paidAt != null || leaseToken != null
			|| leaseUntil != null) {

			throw new IllegalStateException("기존 지급 요청이나 결과가 있는 건은 신규 지급으로 재예약할 수 없습니다.");
		}

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 지급 재예약 사유 코드가 필요합니다.");
		}

		requireFuture(next, now);

		// 이미 재예약됐다면 반복 요청으로 예정 시각을 계속 미루지 않는다.
		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			return;
		}

		nextAttemptAt = next;
		lastErrorCode = errorCode;
	}

	private void validateResponse(WonbankClaimPayoutResponse response) {
		requireRequestSnapshot();

		if (id == null || response.payoutId() != id.longValue() || response.amount() != amount || !currency.equals(
			response.currency()) || !response.destinationAccountRef().equals(destinationAccountRef)) {

			throw new IllegalArgumentException("지급 완료 결과가 원래 지급 요청과 일치하지 않습니다.");
		}
	}

	private void requireRequestSnapshot() {
		if (externalMemberId == null || destinationAccountRef == null || grantRef == null || requestedAt == null) {

			throw new IllegalStateException("최초 지급 요청 정보가 없습니다.");
		}
	}

	private void requireLeaseOwner(String workerLeaseToken, LocalDateTime now) {
		String token = normalizeUuid(workerLeaseToken);

		if (status != Status.CONFIRMING || leaseToken == null || leaseUntil == null || !token.equals(leaseToken)
			|| !now.isBefore(leaseUntil)) {

			throw new IllegalStateException("현재 지급 결과를 반영할 권한이 없는 작업자입니다.");
		}
	}

	private static String normalizeMemberId(String value) {
		if (value == null) {
			throw new IllegalArgumentException("보험 회원 ID가 필요합니다.");
		}

		long memberId = Long.parseLong(value);

		if (memberId <= 0 || !Long.toString(memberId).equals(value)) {
			throw new IllegalArgumentException("보험 회원 ID가 올바르지 않습니다.");
		}

		return value;
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("UUID 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 UUID 형식이어야 합니다.");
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

	private static void requireFuture(LocalDateTime future, LocalDateTime now) {
		if (!future.isAfter(now)) {
			throw new IllegalArgumentException("예정 시각은 현재보다 늦어야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "InsurancePayout[REDACTED]";
	}
}