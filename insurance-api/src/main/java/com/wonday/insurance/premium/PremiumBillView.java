package com.wonday.insurance.premium;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;

/* kwp6zgnrsh */
record PremiumBillView(long billId, long contractId, int installmentNumber, long amount, String currency,
					   OffsetDateTime dueAt, String status, @Nullable String transactionRef,
					   @Nullable OffsetDateTime completedAt, long honeyAmount, long cashAmount, @Nullable String paymentErrorCode) {

	PremiumBillView(long billId, long contractId, int installmentNumber, long amount, String currency,
		OffsetDateTime dueAt, String status, String transactionRef, OffsetDateTime completedAt) {
		this(billId, contractId, installmentNumber, amount, currency, dueAt, status, transactionRef, completedAt, 0L, amount, null);
	}

	static PremiumBillView from(PremiumBill bill) {
		return new PremiumBillView(Objects.requireNonNull(bill.getId()), bill.getContractId(),
			bill.getInstallmentNumber(), bill.getAmount(), bill.getCurrency(),
			Objects.requireNonNull(ApiTime.fromUtc(bill.getDueAt())), bill.getStatus().name(), bill.getTransactionRef(),
			ApiTime.fromUtc(bill.getCompletedAt()), bill.getHoneyAmount(), bill.getCashAmount(), visibleError(bill.getLastErrorCode()));
	}

	@Nullable
	private static String visibleError(@Nullable String code) {
		if (code == null) return null;
		return switch (code) {
			case "WONBANK_PREMIUM_INSUFFICIENT_CASH", "WONBANK_PREMIUM_INSUFFICIENT_HONEY",
				"WONBANK_PREMIUM_INSUFFICIENT_FUNDING" -> code;
			default -> null;
		};
	}

	@Override
	public String toString() {
		return "PremiumBillView[REDACTED]";
	}
}