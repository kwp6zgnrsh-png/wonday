package com.wonday.farm.banking.exception;

import java.util.Objects;

import lombok.Getter;

/* kwp6zgnrsh */
@Getter
public class WonbankCommunicationException extends RuntimeException {

	private final Reason reason;

	public WonbankCommunicationException(Reason reason) {
		super(message(reason));
		this.reason = Objects.requireNonNull(reason, "통신 오류 사유가 필요합니다.");
	}

	private static String message(Reason reason) {
		return switch (Objects.requireNonNull(reason)) {
			case NOT_CONFIGURED -> "원뱅킹 연동이 활성화되지 않았습니다.";

			case TIMEOUT -> "원뱅킹 응답 대기 시간이 초과됐습니다.";

			case TRANSPORT_ERROR -> "원뱅킹과 통신하는 중 오류가 발생했습니다.";

			case RESPONSE_TOO_LARGE -> "원뱅킹 응답이 허용 크기를 초과했습니다.";

			case INVALID_RESPONSE -> "원뱅킹 응답을 올바르게 읽을 수 없습니다.";

			case INTERRUPTED -> "원뱅킹 응답 대기가 중단됐습니다.";
		};
	}

	/* kwp6zgnrsh */
	public enum Reason {
		NOT_CONFIGURED, TIMEOUT, TRANSPORT_ERROR, RESPONSE_TOO_LARGE, INVALID_RESPONSE, INTERRUPTED
	}
}