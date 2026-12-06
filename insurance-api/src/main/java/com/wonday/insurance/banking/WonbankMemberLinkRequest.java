package com.wonday.insurance.banking;

import java.util.Objects;

import com.wonday.insurance.member.NationalityType;

/* kwp6zgnrsh */
public record WonbankMemberLinkRequest(String externalMemberId, String name, NationalityType nationalityType, String phone,
								String identityNumber) {

	public WonbankMemberLinkRequest {
		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("유효한 보험 회원 식별값이 필요합니다.");
		}

		if (name == null || name.isBlank() || name.length() > 100) {
			throw new IllegalArgumentException("회원 이름은 공백이 아닌 1~100자여야 합니다.");
		}

		name = name.strip();

		Objects.requireNonNull(nationalityType, "국적 구분이 필요합니다.");

		if (phone == null || !phone.matches("[0-9]{10,11}")) {
			throw new IllegalArgumentException("전화번호는 숫자 10~11자리여야 합니다.");
		}

		if (identityNumber == null || !identityNumber.matches("[0-9]{6}-?[0-9]{7}")) {
			throw new IllegalArgumentException("주민등록번호 또는 외국인등록번호 형식을 확인해 주세요.");
		}
	}

	@Override
	public String toString() {
		return "WonbankMemberLinkRequest[REDACTED]";
	}
}