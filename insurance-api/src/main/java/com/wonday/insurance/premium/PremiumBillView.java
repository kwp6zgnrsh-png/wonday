package com.wonday.insurance.premium;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;

/* kwp6zgnrsh */
record PremiumBillView(long billId, long contractId, int installmentNumber, long amount, String currency,
					   OffsetDateTime dueAt, String status, @Nullable String transactionRef,
					   @Nullable OffsetDateTime completedAt) {

	static PremiumBillView from(PremiumBill bill) {
		return new PremiumBillView(Objects.requireNonNull(bill.getId()), bill.getContractId(),
			bill.getInstallmentNumber(), bill.getAmount(), bill.getCurrency(),
			Objects.requireNonNull(ApiTime.fromUtc(bill.getDueAt())), bill.getStatus().name(), bill.getTransactionRef(),
			ApiTime.fromUtc(bill.getCompletedAt()));
	}

	@Override
	public String toString() {
		return "PremiumBillView[REDACTED]";
	}
}