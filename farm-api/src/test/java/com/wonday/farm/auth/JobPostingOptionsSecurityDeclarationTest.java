package com.wonday.farm.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// 2026-12-01 farm-job-create 검증(검증자 작성). [소스 검사] SecurityConfig.java 문자열의 선언 순서만 확인한다.
// Spring Security 체인의 실제 401/403·경로 매칭·CSRF 동작을 입증하지 않는다(통합 검증 대상).
@DisplayName("[소스 검사] 공고 등록 선택지 GET의 Security 선언")
class JobPostingOptionsSecurityDeclarationTest {
	private static final String OPTIONS_RULE =
		".requestMatchers(HttpMethod.GET, \"/api/job-postings/options\").hasRole(\"EMPLOYER\")";
	private static final String WORKER_LIST_DETAIL_RULE =
		".requestMatchers(HttpMethod.GET, \"/api/job-postings\", \"/api/job-postings/*\").hasRole(\"WORKER\")";

	private static String source() throws Exception {
		return Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8);
	}

	@Test
	@DisplayName("options 규칙은 GET·EMPLOYER 한 줄이며 공개 상세(/api/job-postings/*) WORKER 규칙보다 먼저 선언")
	void optionsEmployerRuleComesBeforeWorkerDetailRule() throws Exception {
		String source = source();
		List<String> lines = source.lines().filter(line -> line.contains("/api/job-postings/options")).map(String::strip).toList();

		assertThat(lines).containsExactly(OPTIONS_RULE);
		int options = source.indexOf(OPTIONS_RULE);
		int workerDetail = source.indexOf(WORKER_LIST_DETAIL_RULE);
		assertThat(options).isPositive();
		assertThat(workerDetail).as("WORKER 목록·상세 규칙").isPositive();
		assertThat(options).isLessThan(workerDetail);
	}

	@Test
	@DisplayName("options를 permitAll·WORKER로 여는 선언이 없고, 기존 POST 등록·mine 고용주 규칙과 마지막 denyAll은 유지")
	void noBroaderRuleAndExistingRulesKept() throws Exception {
		String source = source();

		assertThat(source).doesNotContain("\"/api/job-postings/options\").permitAll()");
		assertThat(source).doesNotContain("\"/api/job-postings/options\").hasRole(\"WORKER\")");
		assertThat(source).doesNotContain("\"/api/job-postings/options\").hasAnyRole(");
		assertThat(source).contains(".requestMatchers(HttpMethod.POST, \"/api/job-postings\").hasRole(\"EMPLOYER\")");
		int mine = source.indexOf(".requestMatchers(HttpMethod.GET, \"/api/job-postings/mine\").hasRole(\"EMPLOYER\")");
		assertThat(mine).isPositive().isLessThan(source.indexOf(WORKER_LIST_DETAIL_RULE));
		int denyAll = source.indexOf(".anyRequest().denyAll()");
		assertThat(denyAll).isGreaterThan(source.indexOf(OPTIONS_RULE));
	}
}
