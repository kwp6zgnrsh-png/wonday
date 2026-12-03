package com.wonday.wonbankapi.transfer.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class TransferRejectedException extends ResponseStatusException {

	public static final String CODE = "TRANSFER_REJECTED";

	public static final String MESSAGE = "이체를 처리할 수 없습니다. 계좌 정보와 출금 가능 잔액을 확인해 주세요.";

	public TransferRejectedException() {
		super(HttpStatus.CONFLICT, MESSAGE);
	}
}