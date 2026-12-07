package com.wonday.farm.banking.onewon.exception;

import java.util.Objects;

import org.jspecify.annotations.Nullable;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankOneWonException extends RuntimeException {

	private final Reason reason;
	private final @Nullable Integer remainingAttempts;

	public WonbankOneWonException(Reason reason) {
		this(reason, null);
	}

	public WonbankOneWonException(Reason reason, @Nullable Integer remainingAttempts) {
		super(message(reason));

		if (remainingAttempts != null && remainingAttempts.intValue() < 0) {
			throw new IllegalArgumentException("남은 인증 횟수가 올바르지 않습니다.");
		}

		this.reason = Objects.requireNonNull(reason);
		this.remainingAttempts = remainingAttempts;
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case AUTHENTICATION_FAILED -> "원뱅킹 서버 인증 설정을 확인해야 합니다.";
			case INVALID_REQUEST -> "1원 인증 요청 정보를 확인해 주세요.";
			case NOT_AUTHORIZED -> "1원 인증을 진행할 수 있는 회원과 계좌인지 확인해 주세요.";
			case NOT_FOUND -> "1원 인증 대상을 확인할 수 없습니다.";
			case INVALID_CODE -> "인증번호가 일치하지 않습니다.";
			case EXPIRED -> "인증 유효기간이 만료되었습니다.";
			case LOCKED -> "인증번호 입력 가능 횟수를 초과했습니다.";
			case CONFLICT -> "기존 인증 요청 또는 회원 연결 상태를 확인해 주세요.";
			case UNAVAILABLE -> "현재 원뱅킹 인증 결과를 확인할 수 없습니다.";
		};
	}

	/* kwp6zgnrsh */
	public enum Reason {
		AUTHENTICATION_FAILED, INVALID_REQUEST, NOT_AUTHORIZED, NOT_FOUND, INVALID_CODE, EXPIRED, LOCKED, CONFLICT, UNAVAILABLE
	}
}