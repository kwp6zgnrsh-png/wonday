package com.wonday.insurance.banking;

import java.util.Objects;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankPremiumPaymentException extends RuntimeException {

	private final Reason reason;

	public WonbankPremiumPaymentException(Reason reason) {
		super(message(reason));

		this.reason = Objects.requireNonNull(reason);
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case AUTHENTICATION_FAILED -> "원뱅킹 서버 인증 설정을 확인해야 합니다.";

			case NOT_AUTHORIZED -> "보험료 출금에 사용할 수 있는 계좌 동의를 확인하지 못했습니다.";

			case INVALID_REQUEST -> "원뱅킹이 보험료 수납 요청을 거절했습니다.";

			case INSUFFICIENT_CASH -> "보험료 출금 계좌의 잔액이 부족합니다.";
			case INSUFFICIENT_HONEY -> "사용 가능한 꿀머니가 부족합니다.";
			case INSUFFICIENT_FUNDING -> "꿀머니 정산 재원이 부족합니다.";
			case CONFLICT -> "보험료 수납 상태와 출금 계좌를 확인해야 합니다.";

			case UNAVAILABLE -> "현재 원뱅킹 보험료 수납 응답을 확인할 수 없습니다.";
		};
	}

	public enum Reason {
		AUTHENTICATION_FAILED, NOT_AUTHORIZED, INVALID_REQUEST, CONFLICT, INSUFFICIENT_CASH, INSUFFICIENT_HONEY, INSUFFICIENT_FUNDING, UNAVAILABLE
	}
}