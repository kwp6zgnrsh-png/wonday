package com.wonday.wonbankapi.transaction.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;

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

		LocalDateTime normalizedTime = Objects.requireNonNull(recordedAt, "기록 시각이 필요합니다.")
			.truncatedTo(ChronoUnit.MICROS);

		if (normalizedTime.isBefore(transaction.getCompletedAt())) {
			throw new IllegalArgumentException("원장 기록 시각은 거래 완료 시각보다 빠를 수 없습니다.");
		}

		BankEntry entry = new BankEntry();

		entry.transactionId = transaction.getId();
		entry.entryNo = debit ? 1 : 2;
		entry.accountId = debit ? transaction.getSourceAccountId() : transaction.getDestinationAccountId();
		entry.currency = transaction.getCurrency();
		entry.amountSigned = debit ? -transaction.getAmount() : transaction.getAmount();
		entry.recordedAt = normalizedTime;

		return entry;
	}
}