package com.wonday.farm.banking.salary.exception;

import java.util.Objects;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankSalaryPaymentException extends RuntimeException {

	private final Reason reason;

	public WonbankSalaryPaymentException(Reason reason) {
		super(message(reason));
		this.reason = Objects.requireNonNull(reason);
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case INVALID_REQUEST -> "원뱅킹 급여 지급 요청 정보를 확인해야 합니다.";

			case NOT_AUTHORIZED -> "급여 지급에 필요한 회원 연결과 계좌 동의를 확인할 수 없습니다.";

			case CONFLICT -> "급여 지급 요청을 처리할 수 없습니다.";

			case AUTHENTICATION_FAILED -> "원뱅킹 서버 인증 설정을 확인해야 합니다.";

			case UNAVAILABLE -> "현재 원뱅킹 급여 거래를 처리할 수 없습니다.";

			case ATTEMPT_BLOCKED -> "이전 급여 지급 시도는 원뱅킹에서 차단됐습니다.";
		};
	}

	public enum Reason {
		INVALID_REQUEST, NOT_AUTHORIZED, CONFLICT, AUTHENTICATION_FAILED, UNAVAILABLE, ATTEMPT_BLOCKED
	}
}