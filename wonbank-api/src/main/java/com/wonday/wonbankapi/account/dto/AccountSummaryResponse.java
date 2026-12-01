package com.wonday.wonbankapi.account.dto;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;

public record AccountSummaryResponse(
	String accountRef,
	String bankCode,
	String maskedAccountNumber,
	AccountType accountType,
	String currency,
	long balance,
	AccountStatus status
) {

	public static AccountSummaryResponse from(BankAccount account) {
		return new AccountSummaryResponse(
			account.getAccountRef(),
			account.getBankCode(),
			"****-***-**" + account.getLastFour(),
			account.getAccountType(),
			account.getCurrency(),
			account.getBalance(),
			account.getStatus()
		);
	}
}