package com.wonday.farm.banking.onewon.dto;

/* kwp6zgnrsh */
public record WonbankOneWonConfirmRequest(String externalMemberId, String code) {

	public WonbankOneWonConfirmRequest {
		if (externalMemberId == null || !externalMemberId.matches("[1-9][0-9]{0,18}")) {

			throw new IllegalArgumentException("유효한 농업 회원 ID가 필요합니다.");
		}

		Long.parseLong(externalMemberId);

		if (code == null || !code.matches("[0-9]{6}")) {
			throw new IllegalArgumentException("인증번호는 숫자 6자리여야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankOneWonConfirmRequest[REDACTED]";
	}
}