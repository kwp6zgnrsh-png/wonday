package com.wonday.insurance.banking;

import java.util.Objects;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankClaimPayoutException extends RuntimeException {

	private final Reason reason;

	public WonbankClaimPayoutException(Reason reason) {
		super(message(reason));

		this.reason = Objects.requireNonNull(reason);
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case AUTHENTICATION_FAILED -> "원뱅킹 서버 인증 설정을 확인해야 합니다.";

			case NOT_AUTHORIZED -> "보험금 수령에 사용할 수 있는 계좌 동의를 확인하지 못했습니다.";

			case INVALID_REQUEST -> "원뱅킹이 보험금 지급 요청을 거절했습니다.";

			case CONFLICT -> "보험금 지급 상태와 보험사 지급 가능 잔액을 확인해야 합니다.";

			case UNAVAILABLE -> "현재 원뱅킹 보험금 지급 응답을 확인할 수 없습니다.";
		};
	}

	/* kwp6zgnrsh */
	public enum Reason {
		AUTHENTICATION_FAILED, NOT_AUTHORIZED, INVALID_REQUEST, CONFLICT, UNAVAILABLE
	}
}