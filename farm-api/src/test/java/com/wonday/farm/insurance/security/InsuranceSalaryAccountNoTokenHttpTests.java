package com.wonday.farm.insurance.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.MySqlTestDatabase;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

// 농업 세션·CSRF가 필요한 기본 프로필과 내부 토큰 미설정 상태를 별도 실제 서버에서 확인한다.
@Tag("integration")
@ActiveProfiles("insurance-salary-security-test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
	properties = "farm.insurance.service-token=")
@Import(MySqlTestDatabase.class)
class InsuranceSalaryAccountNoTokenHttpTests extends InsuranceSalaryAccountHttpSupport {

	@Test
	void unconfiguredServiceTokenRejectsMissingAndProvidedBearer() throws Exception {
		var worker = member(MemberRole.WORKER, "020");
		tokenRejected(get(internal(worker.getId()), null, null));
		tokenRejected(get(internal(worker.getId()), "Bearer " + SERVICE_TOKEN, null));
	}

	@Test
	void removedDemoRoutesRemainDenied() throws Exception {
		var worker = member(MemberRole.WORKER, null);
		var browser = login(worker);
		// 삭제된 demo 경로는 허용하지 않으므로 로그인한 요청도 denyAll의 403으로 차단된다.
		assertThat(get(REMOVED_DEMO_PAGE, null, browser.sessionId()).statusCode()).isEqualTo(403);
		var response = get(REMOVED_DEMO_API, null, browser.sessionId());
		assertThat(response.statusCode()).isEqualTo(403);
		noStore(response);
		assertThat(response.body()).doesNotContain("bankCode", "registered");
	}
}
