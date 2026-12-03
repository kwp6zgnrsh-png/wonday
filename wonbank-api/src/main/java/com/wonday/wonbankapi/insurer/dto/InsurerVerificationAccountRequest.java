package com.wonday.wonbankapi.insurer.dto;

import java.nio.charset.StandardCharsets;

public record InsurerVerificationAccountRequest(String loginId, String password, String name, String phone) {

	public InsurerVerificationAccountRequest {
		if (loginId == null || !loginId.matches("[A-Za-z0-9._-]{4,12}")) {
			throw new IllegalArgumentException("로그인 ID는 영문·숫자·마침표·밑줄·하이픈 4~12자여야 합니다.");
		}

		if (password == null || password.isBlank() || password.length() < 8
			|| password.getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new IllegalArgumentException("비밀번호는 8자 이상이며 UTF-8 기준 72바이트 이하여야 합니다.");
		}

		name = name == null ? "" : name.strip();

		if (name.isEmpty() || name.length() > 100) {
			throw new IllegalArgumentException("보험사 이름은 1~100자여야 합니다.");
		}

		if (phone == null || !phone.matches("[0-9]{10,11}")) {
			throw new IllegalArgumentException("전화번호는 숫자 10~11자리여야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "InsurerVerificationAccountRequest[REDACTED]";
	}
}