package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class InitialAdminAccountService {

	private final MemberRepository members;
	private final PasswordEncoder passwords;
	private final MemberLoginIdPolicy loginIds;

	@Transactional
	public void initialize(InitialAdminProperties properties) {
		if (!properties.configured()) return;
		properties.validate();
		String loginId = properties.loginId().trim();
		if (loginIds.reserved(loginId)) throw new IllegalStateException("Initial administrator login ID is reserved");
		// 사전 조회 후 INSERT 대신 UNIQUE 키의 원자적 INSERT를 사용한다.
		// 여러 인스턴스가 함께 시작해도 한 계정만 생성하며 기존 행은 어떤 필드도 바꾸지 않는다.
		members.ensureInitialAdmin(loginId, passwords.encode(properties.password()), properties.name().strip());
		// REPEATABLE_READ의 이전 스냅샷 대신, 선행 인스턴스가 생성·커밋한 현재 행을 읽는다.
		Member account = members.findInitialAdminForUpdate(loginId).orElseThrow();
		if (account.getRole() != MemberRole.ADMIN) {
			throw new IllegalStateException("Initial administrator login ID belongs to a non-administrator; existing account was preserved");
		}
	}
}
