package com.wonday.farm.salary.payment.exception;

import java.util.Objects;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class SalaryPaymentException extends RuntimeException {

	private final Reason reason;

	public SalaryPaymentException(Reason reason) {
		super(message(reason));
		this.reason = Objects.requireNonNull(reason);
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case PAYMENT_NOT_FOUND -> "급여 지급 건을 찾을 수 없습니다.";

			case MEMBER_NOT_ELIGIBLE -> "급여 지급 대상 회원 정보를 확인해 주세요.";

			case ACCOUNT_NOT_AVAILABLE -> "고용주와 근로자의 급여 계좌 연결 및 동의를 확인해 주세요.";
		};
	}

	public enum Reason {
		PAYMENT_NOT_FOUND, MEMBER_NOT_ELIGIBLE, ACCOUNT_NOT_AVAILABLE
	}
}