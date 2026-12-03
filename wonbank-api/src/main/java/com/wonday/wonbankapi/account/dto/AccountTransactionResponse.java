package com.wonday.wonbankapi.account.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository.TransactionHistoryRow;

public record AccountTransactionResponse(
	Long entryId,
	String transactionRef,
	TransactionType transactionType,
	long amountSigned,
	String currency,
	String depositorName,
	OffsetDateTime recordedAt
) {

	public static AccountTransactionResponse from(
		TransactionHistoryRow row
	) {
		return new AccountTransactionResponse(
			row.getEntryId(),
			row.getTransactionRef(),
			row.getTransactionType(),
			row.getAmountSigned(),
			row.getCurrency(),
			row.getDepositorName(),
			row.getRecordedAt()
				.atOffset(ZoneOffset.UTC)
				.withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}
}