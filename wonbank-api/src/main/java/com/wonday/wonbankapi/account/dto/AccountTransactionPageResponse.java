package com.wonday.wonbankapi.account.dto;

import java.util.List;

public record AccountTransactionPageResponse(
	List<AccountTransactionResponse> transactions,
	Long nextCursor,
	boolean hasNext
) {

	public AccountTransactionPageResponse {
		transactions = List.copyOf(transactions);
	}
}