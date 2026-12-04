package com.wonday.wonbankapi.outbox.exception;

import java.io.Serial;

import lombok.Getter;

@Getter
public class OutboxDeliveryException extends RuntimeException {

	@Serial
	private static final long serialVersionUID = 1L;

	private final String errorCode;

	public OutboxDeliveryException(String errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}

	public OutboxDeliveryException(String errorCode, String message, Throwable cause) {
		super(message, cause);
		this.errorCode = errorCode;
	}
}