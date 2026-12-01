package com.wonday.insurance.member;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** 초기 생성에만 쓰는 설정이다. 기존 관리자의 비밀번호를 재설정하는 용도가 아니다. */
@ConfigurationProperties("insurance.admin-bootstrap")
public record InitialAdminProperties(String loginId, String password, String name) {

	boolean configured() {
		return (loginId != null && !loginId.isEmpty()) || (password != null && !password.isEmpty());
	}

	void validate() {
		if (loginId == null || loginId.isBlank() || loginId.length() > 100
			|| loginId.codePoints().anyMatch(Character::isISOControl)
			|| password == null || password.isBlank() || password.length() < 12
			|| password.getBytes(StandardCharsets.UTF_8).length > 72
			|| password.codePoints().anyMatch(Character::isISOControl)
			|| name == null || name.isBlank() || name.length() > 100
			|| name.codePoints().anyMatch(Character::isISOControl)) {
			// 설정 오류에도 비밀번호·아이디 원문을 예외나 자동 생성 toString으로 출력하지 않는다.
			throw new IllegalStateException("Initial administrator configuration is invalid; set a login ID, name and a 12-character minimum password (at most 72 UTF-8 bytes)");
		}
	}

	@Override public String toString() { return "InitialAdminProperties[redacted]"; }
}
