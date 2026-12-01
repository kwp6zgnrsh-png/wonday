package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AdminDemoAccountService {
	static final String LOGIN_ID = "__wonday_demo_admin__";
	static final String DISABLED_PASSWORD = "!DEMO_SESSION_ONLY!";
	private final MemberRepository members;

	@Transactional
	public MemberPrincipal principal() {
		// UNIQUE 키로 최초 요청을 직렬화하며, 기존 회원의 역할·비밀번호는 절대 덮어쓰지 않는다.
		members.ensureDemoAdmin(LOGIN_ID, DISABLED_PASSWORD);
		Member account = members.findByLoginId(LOGIN_ID).orElseThrow();
		if (account.getRole() != MemberRole.DEMO_ADMIN || !DISABLED_PASSWORD.equals(account.getPasswordHash())) {
			throw new IllegalStateException("Reserved demo account is unavailable");
		}
		return new MemberPrincipal(account);
	}
}
