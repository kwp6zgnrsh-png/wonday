package com.wonday.wonbankapi.customer.exception;

public class IdentityAlreadyRegisteredException extends RuntimeException {

	public IdentityAlreadyRegisteredException() {
		super("이미 등록된 식별번호입니다.");
	}
}