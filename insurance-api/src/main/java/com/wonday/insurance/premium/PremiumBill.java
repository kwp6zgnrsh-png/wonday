package com.wonday.insurance.premium;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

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
@Table(name = "premium_bill")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PremiumBill {

	enum Status {
		READY, CONFIRMING, PAID, CANCELLED
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "contract_id", nullable = false, updatable = false)
	private long contractId;

	@Column(name = "installment_number", nullable = false, updatable = false)
	private int installmentNumber;

	@Column(nullable = false, updatable = false)
	private long amount;

	@Column(nullable = false, length = 3, updatable = false)
	private String currency;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "due_at", nullable = false, updatable = false)
	private LocalDateTime dueAt;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@Nullable
	@Column(name = "external_member_id", length = 19)
	private String externalMemberId;

	@Nullable
	@Column(name = "source_account_ref", length = 36)
	private String sourceAccountRef;

	@Nullable
	@Column(name = "grant_ref", length = 36)
	private String grantRef;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "requested_at")
	private LocalDateTime requestedAt;

	// null은 아직 고객이 납부 구성을 선택하지 않은 청구다.
	// 동의 교체로 READY로 돌아가도 최초 선택은 유지한다.
	@Nullable
	@Column(name = "honey_amount")
	private Long selectedHoneyAmount;

	@Column(name = "payment_attempt_number", nullable = false)
	private long paymentAttemptNumber = 1L;

	@Nullable
	@Column(name = "transaction_ref", length = 36)
	private String transactionRef;

	@Nullable
	@Column(name = "insurer_account_ref", length = 36)
	private String insurerAccountRef;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "completed_at")
	private LocalDateTime completedAt;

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

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	static PremiumBill create(long contractId, PremiumBillScheduleItem item, LocalDateTime nowUtc) {
		if (contractId <= 0) {
			throw new IllegalArgumentException("유효한 보험 계약 ID가 필요합니다.");
		}

		Objects.requireNonNull(item, "납부 일정이 필요합니다.");

		if (item.installmentNumber() < 1 || item.installmentNumber() > 12 || item.amount() <= 0) {
			throw new IllegalArgumentException("유효한 납부 회차와 금액이 필요합니다.");
		}

		LocalDateTime created = normalizeTime(nowUtc);
		LocalDateTime due = normalizeTime(item.dueAtUtc());

		PremiumBill bill = new PremiumBill();

		bill.contractId = contractId;
		bill.installmentNumber = item.installmentNumber();
		bill.amount = item.amount();
		bill.currency = "KRW";
		bill.dueAt = due;
		bill.status = Status.READY;
		bill.createdAt = created;
		bill.updatedAt = created;

		return bill;
	}

	void reopenWithNextAttempt(String workerLeaseToken, long expectedAttemptNumber, long nextAttemptNumber,
		String expectedGrantRef, String newGrantRef, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		requireLeaseOwner(workerLeaseToken, now);

		if (paymentAttemptNumber != expectedAttemptNumber) {
			throw new IllegalStateException("현재 청구의 출금 시도 번호가 변경되었습니다.");
		}

		if (paymentAttemptNumber == Long.MAX_VALUE || nextAttemptNumber != paymentAttemptNumber + 1L) {
			throw new IllegalArgumentException("원뱅킹이 허용한 바로 다음 출금 시도 번호가 필요합니다.");
		}

		String previousGrant = normalizeUuid(expectedGrantRef);
		String replacementGrant = normalizeUuid(newGrantRef);

		if (externalMemberId == null || sourceAccountRef == null || grantRef == null || requestedAt == null) {
			throw new IllegalStateException("정리할 기존 출금 요청 정보가 없습니다.");
		}

		if (!grantRef.equals(previousGrant)) {
			throw new IllegalStateException("원뱅킹에서 정리한 이전 출금 동의가 일치하지 않습니다.");
		}

		if (grantRef.equals(replacementGrant)) {
			throw new IllegalArgumentException("이전 동의와 다른 새 출금 동의가 필요합니다.");
		}

		if (transactionRef != null || insurerAccountRef != null || completedAt != null) {
			throw new IllegalStateException("성공 결과가 있는 청구는 다시 납부할 수 없습니다.");
		}

		// 모든 검증이 끝난 뒤 다음 시도의 준비 상태로 전환한다.
		paymentAttemptNumber = nextAttemptNumber;
		status = Status.READY;

		externalMemberId = null;
		sourceAccountRef = null;
		grantRef = null;
		requestedAt = null;

		leaseToken = null;
		leaseUntil = null;
		nextAttemptAt = null;
		lastErrorCode = null;

		touch(now);
	}

	void startPayment(String externalMemberId, String sourceAccountRef, String grantRef, String leaseToken,
		LocalDateTime leaseUntilUtc, LocalDateTime nowUtc) {
		startPayment(externalMemberId, sourceAccountRef, grantRef, leaseToken, leaseUntilUtc, nowUtc, getHoneyAmount());
	}

	long getHoneyAmount() {
		return selectedHoneyAmount == null ? 0L : selectedHoneyAmount;
	}

	long getCashAmount() {
		return amount - getHoneyAmount();
	}

	void validateHoneySelection(long honeyAmount) {
		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("사용 꿀머니는 0 이상 보험료 이하여야 합니다.");
		}
		if (selectedHoneyAmount != null && selectedHoneyAmount.longValue() != honeyAmount) {
			throw new IllegalStateException("이미 시작한 납부의 꿀머니 사용액은 변경할 수 없습니다.");
		}
	}

	void startPayment(String externalMemberId, String sourceAccountRef, String grantRef, String leaseToken,
		LocalDateTime leaseUntilUtc, LocalDateTime nowUtc, long honeyAmount) {
		validateHoneySelection(honeyAmount);
		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.READY) {
			throw new IllegalStateException("새 수납을 시작할 수 없는 청구 상태입니다.");
		}

		if (now.isBefore(dueAt)) {
			throw new IllegalStateException("납부 예정일 이전에는 수납을 시작할 수 없습니다.");
		}

		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			throw new IllegalStateException("아직 재시도할 수 없는 청구입니다.");
		}

		// 이전 요청의 결과가 남아 있는 상태에서 새 요청으로 덮어쓰지 않는다.
		if (this.externalMemberId != null || this.sourceAccountRef != null || this.grantRef != null
			|| requestedAt != null || this.leaseToken != null || leaseUntil != null) {
			throw new IllegalStateException("기존 수납 요청의 결과를 먼저 확인해야 합니다.");
		}

		String memberId = normalizeMemberId(externalMemberId);
		String accountRef = normalizeUuid(sourceAccountRef);
		String normalizedGrantRef = normalizeUuid(grantRef);
		String token = normalizeUuid(leaseToken);
		LocalDateTime until = normalizeTime(leaseUntilUtc);

		if (!until.isAfter(now)) {
			throw new IllegalArgumentException("선점 만료 시각은 현재보다 늦어야 합니다.");
		}

		// 검증이 모두 끝난 뒤 한 번에 상태를 변경한다.
		this.selectedHoneyAmount = honeyAmount;
		this.externalMemberId = memberId;
		this.sourceAccountRef = accountRef;
		this.grantRef = normalizedGrantRef;
		this.requestedAt = now;
		this.status = Status.CONFIRMING;

		this.leaseToken = token;
		this.leaseUntil = until;
		this.nextAttemptAt = null;
		this.lastErrorCode = null;

		touch(now);
	}

	void claimForRecovery(String newLeaseToken, LocalDateTime newLeaseUntilUtc, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.CONFIRMING) {
			throw new IllegalStateException("결과 확인이 필요한 청구만 복구할 수 있습니다.");
		}

		if (externalMemberId == null || sourceAccountRef == null || grantRef == null || requestedAt == null) {
			throw new IllegalStateException("복구할 원래 수납 요청 정보가 없습니다.");
		}

		if (leaseUntil != null && now.isBefore(leaseUntil)) {
			throw new IllegalStateException("다른 작업자가 처리 중인 청구입니다.");
		}

		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			throw new IllegalStateException("아직 결과를 다시 확인할 시각이 아닙니다.");
		}

		String token = normalizeUuid(newLeaseToken);
		LocalDateTime until = normalizeTime(newLeaseUntilUtc);

		if (!until.isAfter(now)) {
			throw new IllegalArgumentException("선점 만료 시각은 현재보다 늦어야 합니다.");
		}

		// 인계 시 기존 작업자의 토큰을 재사용하지 않는다.
		if (token.equals(leaseToken)) {
			throw new IllegalArgumentException("새로운 선점 토큰이 필요합니다.");
		}

		this.leaseToken = token;
		this.leaseUntil = until;
		this.nextAttemptAt = null;

		// 회원·계좌·동의·최초 요청 시각은 그대로 유지한다.
		touch(now);
	}

	void completePayment(String workerLeaseToken, PremiumPaymentReceipt receipt, LocalDateTime nowUtc) {
		Objects.requireNonNull(receipt, "수납 완료 정보가 필요합니다.");

		LocalDateTime now = normalizeTime(nowUtc);

		validateReceipt(receipt);

		if (status != Status.PAID) {
			requireLeaseOwner(workerLeaseToken, now);
		}

		storeSuccess(receipt, now);
	}

	void completeFromCallback(PremiumPaymentReceipt receipt, LocalDateTime nowUtc) {
		Objects.requireNonNull(receipt, "수납 완료 정보가 필요합니다.");

		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.CONFIRMING && status != Status.PAID) {
			throw new IllegalStateException("기존 수납 요청이 있는 청구만 콜백으로 완료할 수 있습니다.");
		}

		if (externalMemberId == null || sourceAccountRef == null || grantRef == null || requestedAt == null) {

			throw new IllegalStateException("콜백과 대조할 최초 수납 요청 정보가 없습니다.");
		}

		validateReceipt(receipt);
		storeSuccess(receipt, now);
	}

	private void storeSuccess(PremiumPaymentReceipt receipt, LocalDateTime now) {
		LocalDateTime completed = normalizeTime(receipt.completedAtUtc());

		if (status == Status.PAID) {
			if (!receipt.transactionRef().equals(transactionRef) || !receipt.insurerAccountRef()
				.equals(insurerAccountRef) || !completed.equals(completedAt)) {

				throw new IllegalStateException("이미 저장된 수납 완료 결과와 다릅니다.");
			}

			return;
		}

		transactionRef = receipt.transactionRef();
		insurerAccountRef = receipt.insurerAccountRef();
		completedAt = completed;
		status = Status.PAID;

		leaseToken = null;
		leaseUntil = null;
		nextAttemptAt = null;
		lastErrorCode = null;

		touch(now);
	}

	void deferConfirmation(String workerLeaseToken, String errorCode, LocalDateTime nextAttemptAtUtc,
		LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		requireLeaseOwner(workerLeaseToken, now);

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 재확인 사유 코드가 필요합니다.");
		}

		LocalDateTime next = normalizeTime(nextAttemptAtUtc);

		if (!next.isAfter(now)) {
			throw new IllegalArgumentException("다음 확인 시각은 현재보다 늦어야 합니다.");
		}

		// 결과를 확인하지 못했으므로 CONFIRMING과 요청 스냅샷을 유지한다.
		nextAttemptAt = next;
		lastErrorCode = errorCode;
		leaseToken = null;
		leaseUntil = null;

		touch(now);
	}

	void deferPaymentStart(String errorCode, LocalDateTime nextAttemptAtUtc, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);
		LocalDateTime next = normalizeTime(nextAttemptAtUtc);

		if (status != Status.READY) {
			throw new IllegalStateException("출금을 시작하지 않은 청구만 신규 출금을 재예약할 수 있습니다.");
		}

		if (externalMemberId != null || sourceAccountRef != null || grantRef != null || requestedAt != null
			|| leaseToken != null || leaseUntil != null || transactionRef != null || insurerAccountRef != null
			|| completedAt != null) {
			throw new IllegalStateException("기존 수납 요청이나 처리 결과가 있는 청구는 재예약할 수 없습니다.");
		}

		if (now.isBefore(dueAt)) {
			throw new IllegalStateException("납부 예정일 이전의 청구는 재예약할 수 없습니다.");
		}

		if (errorCode == null || !errorCode.matches("[A-Z0-9_]{1,64}")) {
			throw new IllegalArgumentException("올바른 신규 출금 재시도 사유 코드가 필요합니다.");
		}

		if (!next.isAfter(now)) {
			throw new IllegalArgumentException("다음 출금 시도 시각은 현재보다 늦어야 합니다.");
		}

		// 다른 작업자가 이미 재예약했다면 예정 시각을 계속 뒤로 밀지 않는다.
		if (nextAttemptAt != null && now.isBefore(nextAttemptAt)) {
			return;
		}

		nextAttemptAt = next;
		lastErrorCode = errorCode;

		touch(now);
	}

	void clearStartRetryForManualPayment(LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status != Status.READY) {
			throw new IllegalStateException("출금 전 청구만 직접 납부 대기 시간을 해제할 수 있습니다.");
		}

		if (externalMemberId != null || sourceAccountRef != null || grantRef != null || requestedAt != null
			|| leaseToken != null || leaseUntil != null || transactionRef != null || insurerAccountRef != null
			|| completedAt != null) {
			throw new IllegalStateException("기존 수납 요청이 있는 청구의 대기 시간을 해제할 수 없습니다.");
		}

		if (now.isBefore(dueAt)) {
			throw new IllegalStateException("납부 예정일 이전에는 직접 납부할 수 없습니다.");
		}

		if (nextAttemptAt == null && lastErrorCode == null) {
			return;
		}

		nextAttemptAt = null;
		lastErrorCode = null;

		touch(now);
	}

	private void validateReceipt(PremiumPaymentReceipt receipt) {
		if (receipt.contractId() != contractId || receipt.installmentNumber() != installmentNumber
			|| receipt.honeyAmount() != getHoneyAmount() || receipt.amount() != amount || !receipt.currency().equals(currency) || !receipt.sourceAccountRef()
			.equals(sourceAccountRef)) {
			throw new IllegalArgumentException("수납 완료 결과가 청구 요청과 일치하지 않습니다.");
		}
	}

	private void requireLeaseOwner(String workerLeaseToken, LocalDateTime nowUtc) {
		String token = normalizeUuid(workerLeaseToken);

		if (status != Status.CONFIRMING || leaseToken == null || leaseUntil == null || !token.equals(leaseToken)
			|| !nowUtc.isBefore(leaseUntil)) {
			throw new IllegalStateException("현재 수납 처리를 완료할 권한이 없는 작업자입니다.");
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
			throw new IllegalArgumentException("계좌·동의·선점 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("올바른 UUID 참조값이 필요합니다.");
		}

		return normalized;
	}

	private void touch(LocalDateTime nowUtc) {
		// 시계가 뒤로 조정돼도 변경 시각을 되돌리지 않는다.
		if (nowUtc.isAfter(updatedAt)) {
			updatedAt = nowUtc;
		}
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.isBefore(MYSQL_MIN) || normalized.isAfter(MYSQL_MAX)) {
			throw new IllegalArgumentException("시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "PremiumBill[REDACTED]";
	}
}