package com.wonday.farm.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;

// /demo/job-work-group 페이지 제공 선언. 컨트롤러 메서드를 직접 호출하고 애너테이션만 확인한다.
// 실제 프로필별 빈 등록·SecurityConfig의 permitAll·브라우저 렌더링은 검증하지 않는다(통합 검증 대상).
// 화면 스크립트 동작은 farm-api/docs/verification/2026-11-30-job-work-group/farm-job-work-group.test.mjs에서 본다.
@DisplayName("farm-demo 작업군 확인 페이지 제공")
class JobWorkGroupDemoPageTest {
	@Test
	@DisplayName("farm-demo 프로필 컨트롤러만 제공, GET /demo/job-work-group, HTML·no-store, 번들 페이지 반환")
	void servesBundledPageOnlyInDemoProfile() throws Exception {
		assertThat(AuthDemoPage.class.getAnnotation(Profile.class).value()).containsExactly("farm-demo");
		var method = AuthDemoPage.class.getDeclaredMethod("workGroupPage");
		var mapping = method.getAnnotation(GetMapping.class);
		assertThat(mapping.value()).containsExactly("/demo/job-work-group");
		assertThat(mapping.produces()).containsExactly("text/html;charset=UTF-8");

		var response = new AuthDemoPage().workGroupPage();
		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getHeaders().getCacheControl()).contains("no-store");
		var page = response.getBody();
		assertThat(page).isNotNull();
		assertThat(page.exists()).isTrue();
		assertThat(page.getContentAsString(StandardCharsets.UTF_8)).contains("작업군 등록 · 수정 확인");
	}
}
