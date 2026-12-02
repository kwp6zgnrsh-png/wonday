package com.wonday.wonbankapi.memberlink.exception;

public class OneWonVerificationRequiredException extends RuntimeException {

	public OneWonVerificationRequiredException() {
		super("농업 회원 연결은 1원 인증을 완료해야 합니다.");
	}
}