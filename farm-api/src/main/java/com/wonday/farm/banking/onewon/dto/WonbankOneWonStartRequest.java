package com.wonday.farm.banking.onewon.dto;

import java.util.Objects;

import com.wonday.farm.member.identity.NationalityType;

/* kwp6zgnrsh */
public record WonbankOneWonStartRequest(String externalMemberId, String name, NationalityType nationalityType,
										String phone, String identityNumber, String bankCode, String accountNumber) {

	public WonbankOneWonStartRequest {
		if (externalMemberId == null || !externalMemberId.matches("[1-9][0-9]{0,18}")) {

			throw new IllegalArgumentException("유효한 농업 회원 ID가 필요합니다.");
		}

		// 농업 회원 ID의 실제 저장 범위까지 확인한다.
		Long.parseLong(externalMemberId);

		if (name == null || name.isBlank() || name.length() > 100) {
			throw new IllegalArgumentException("회원 이름을 확인해 주세요.");
		}

		Objects.requireNonNull(nationalityType, "내외국인 구분이 필요합니다.");

		if (phone == null || !phone.matches("[0-9]{10,11}")) {
			throw new IllegalArgumentException("전화번호를 확인해 주세요.");
		}

		if (identityNumber == null || !identityNumber.matches("[0-9]{6}-?[0-9]{7}")) {

			throw new IllegalArgumentException("식별번호를 확인해 주세요.");
		}

		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalArgumentException("은행 코드를 확인해 주세요.");
		}

		if (accountNumber == null || !accountNumber.matches("(?:[0-9]{13}|[0-9]{4}-[0-9]{3}-[0-9]{6})")) {
			throw new IllegalArgumentException("계좌번호를 확인해 주세요.");
		}
	}

	@Override
	public String toString() {
		return "WonbankOneWonStartRequest[REDACTED]";
	}
}