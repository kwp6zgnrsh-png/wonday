package com.wonday.wonbankapi.account.dto;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;

public record AccountOpenResponse(String accountRef, String bankCode, String accountNumber, AccountType accountType,
								  String currency, long balance, AccountStatus status) {

	public static AccountOpenResponse from(BankAccount account, String rawAccountNumber) {
		String formattedNumber = rawAccountNumber.substring(0, 4) + "-" + rawAccountNumber.substring(4, 7) + "-"
			+ rawAccountNumber.substring(7);

		return new AccountOpenResponse(account.getAccountRef(), account.getBankCode(), formattedNumber,
			account.getAccountType(), account.getCurrency(), account.getBalance(), account.getStatus());
	}

	@Override
	public String toString() {
		return "AccountOpenResponse[REDACTED]";
	}
}