package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class PublicAdminAccountService {

	static final String LOGIN_ID = "__wonday_public_admin__";
	static final String DISABLED_PASSWORD = "!PUBLIC_SESSION_ONLY!";
	private final MemberRepository members;

	@Transactional
	public MemberPrincipal principal() {
		// UNIQUE 키가 동시 첫 방문을 직렬화한다. 기존 행의 비밀번호·이름·역할은 바꾸지 않는다.
		members.ensurePublicAdmin(LOGIN_ID, DISABLED_PASSWORD);
		// 앞선 인스턴스가 생성한 행도 이전 읽기 스냅샷에 가리지 않도록 현재 행을 잠금 조회한다.
		var account = members.findPublicAdminForUpdate(LOGIN_ID).orElseThrow();
		if (account.getRole() != MemberRole.ADMIN || !DISABLED_PASSWORD.equals(account.getPasswordHash())) {
			throw new IllegalStateException("Reserved public administrator account is unavailable");
		}
		return new MemberPrincipal(account);
	}
}
