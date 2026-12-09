package com.wonday.wonbankapi.transaction.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_entry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankEntry {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "transaction_id", nullable = false)
	private Long transactionId;

	@Column(name = "entry_no", nullable = false)
	private int entryNo;

	@Column(name = "account_id", nullable = false)
	private Long accountId;

	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Column(name = "amount_signed", nullable = false)
	private long amountSigned;

	@Column(name = "recorded_at", nullable = false)
	private LocalDateTime recordedAt;

	public static BankEntry debit(BankTransaction transaction, LocalDateTime recordedAt) {
		return create(transaction, true, recordedAt);
	}

	public static BankEntry credit(BankTransaction transaction, LocalDateTime recordedAt) {
		return create(transaction, false, recordedAt);
	}

	public static BankEntry honeyFundingDebit(BankTransaction transaction, LocalDateTime recordedAt) {
		// 공통 성공 상태·시간 검증을 거친 뒤 정산 재원 출금으로 전환한다.
		BankEntry entry = create(transaction, false, recordedAt);
		if (transaction.getTransactionType() != TransactionType.PREMIUM || transaction.getHoneyAmount() <= 0
			|| transaction.getHoneyFundingAccountId() == null) {
			throw new IllegalArgumentException("꿀머니를 사용하는 보험료 거래가 필요합니다.");
		}
		entry.entryNo = 3;
		entry.accountId = transaction.getHoneyFundingAccountId();
		entry.amountSigned = -transaction.getHoneyAmount();
		return entry;
	}

	private static BankEntry create(BankTransaction transaction, boolean debit, LocalDateTime recordedAt) {
		Objects.requireNonNull(transaction, "거래가 필요합니다.");

		if (transaction.getId() == null || transaction.getId() <= 0) {
			throw new IllegalArgumentException("DB에 저장된 거래가 필요합니다.");
		}

		if (transaction.getStatus() != Status.SUCCEEDED) {
			throw new IllegalStateException("성공한 거래만 원장에 기록할 수 있습니다.");
		}

		if (transaction.getAmount() <= 0) {
			throw new IllegalArgumentException("거래 금액은 0보다 커야 합니다.");
		}

		if (!"KRW".equals(transaction.getCurrency()) && !("USD".equals(transaction.getCurrency())
            && (transaction.getTransactionType() == TransactionType.TRANSFER || transaction.getTransactionType() == TransactionType.FX_EXCHANGE))) {
			throw new IllegalArgumentException("지원하지 않는 거래 통화입니다.");
		}

		validateAccounts(transaction, debit);

		LocalDateTime normalizedTime = Objects.requireNonNull(recordedAt, "기록 시각이 필요합니다.")
			.truncatedTo(ChronoUnit.MICROS);

		LocalDateTime completedAt = transaction.getCompletedAt();

		if (completedAt == null) {
			throw new IllegalStateException("성공한 거래의 완료 시각이 필요합니다.");
		}

		if (normalizedTime.isBefore(completedAt)) {
			throw new IllegalArgumentException("원장 기록 시각은 거래 완료 시각보다 빠를 수 없습니다.");
		}

		BankEntry entry = new BankEntry();

		entry.transactionId = transaction.getId();

		// 기존 규칙 유지: 출금 1번, 입금 2번.
		// 모의 자금 공급은 입금 2번만 기록한다.
		entry.entryNo = debit ? 1 : 2;

		entry.accountId = debit ? transaction.getSourceAccountId() : transaction.getDestinationAccountId();

		entry.currency = debit ? transaction.getCurrency() : transaction.getCreditCurrency();

		long debitAmount = transaction.getTransactionType() == TransactionType.PREMIUM
			? transaction.getCashAmount() : transaction.getAmount();
		if (debit && debitAmount <= 0) {
			throw new IllegalArgumentException("현금 출금액이 없는 거래는 고객 출금 원장을 생성하지 않습니다.");
		}
		entry.amountSigned = debit ? -debitAmount : transaction.getCreditAmount();

		entry.recordedAt = normalizedTime;

		return entry;
	}

	private static void validateAccounts(BankTransaction transaction, boolean debit) {
		Long destinationAccountId = transaction.getDestinationAccountId();

		if (destinationAccountId == null || destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 입금 계좌 ID가 필요합니다.");
		}

		Long sourceAccountId = transaction.getSourceAccountId();

		TransactionType transactionType = Objects.requireNonNull(transaction.getTransactionType(), "거래 유형이 필요합니다.");

		if (transactionType == TransactionType.MOCK_FUNDING) {
			if (debit) {
				throw new IllegalStateException("모의 자금 공급에는 출금 원장을 생성할 수 없습니다.");
			}

			if (sourceAccountId != null) {
				throw new IllegalArgumentException("모의 자금 공급에는 출금 계좌를 지정할 수 없습니다.");
			}

			if (transaction.getClientService() != ClientService.WONBANK) {
				throw new IllegalArgumentException("모의 자금 공급의 호출 서비스는 WONBANK여야 합니다.");
			}

			if (transaction.getDebitGrantId() != null || transaction.getReversalOfTransactionId() != null) {
				throw new IllegalArgumentException("모의 자금 공급에는 출금 동의와 원거래를 지정할 수 없습니다.");
			}

			return;
		}

		if (sourceAccountId == null || sourceAccountId <= 0) {
			throw new IllegalArgumentException("유효한 출금 계좌 ID가 필요합니다.");
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException("출금 계좌와 입금 계좌는 달라야 합니다.");
		}
	}
}