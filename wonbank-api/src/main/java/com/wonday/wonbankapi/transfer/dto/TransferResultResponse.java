package com.wonday.wonbankapi.transfer.dto;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.jspecify.annotations.Nullable;

import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository.TransferResultRow;

public record TransferResultResponse(
	String transferRef,
	String transactionRef,
	String sourceAccountRef,
	String destinationBankCode,
	String destinationLastFour,
	long amount,
	String currency,
	Status status,
	@Nullable String failureCode,
	OffsetDateTime requestedAt,
	@Nullable OffsetDateTime completedAt
) {

	public static TransferResultResponse from(TransferResultRow row) {
		LocalDateTime completedAt = row.getCompletedAt();

		return new TransferResultResponse(
			row.getTransferRef(),
			row.getTransactionRef(),
			row.getSourceAccountRef(),
			row.getDestinationBankCode(),
			row.getDestinationLastFour(),
			row.getAmount(),
			row.getCurrency(),
			row.getStatus(),
			row.getFailureCode(),
			toKorea(row.getRequestedAt()),
			completedAt == null ? null : toKorea(completedAt)
		);
	}

	private static OffsetDateTime toKorea(LocalDateTime utc) {
		return utc.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9));
	}
}