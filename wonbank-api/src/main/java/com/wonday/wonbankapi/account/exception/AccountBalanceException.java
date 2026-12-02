package com.wonday.wonbankapi.account.exception;

import lombok.Getter;

@Getter
public class AccountBalanceException extends RuntimeException {

	public enum Reason {
		ACCOUNT_INACTIVE, INSUFFICIENT_BALANCE, BALANCE_LIMIT_EXCEEDED
	}

	private final Reason reason;

	public AccountBalanceException(Reason reason) {
		super(message(reason));
		this.reason = reason;
	}

	private static String message(Reason reason) {
		return switch (reason) {
			case ACCOUNT_INACTIVE -> "입출금할 수 없는 계좌 상태입니다.";
			case INSUFFICIENT_BALANCE -> "계좌 잔액이 부족합니다.";
			case BALANCE_LIMIT_EXCEEDED -> "계좌 잔액 한도를 초과합니다.";
		};
	}
}