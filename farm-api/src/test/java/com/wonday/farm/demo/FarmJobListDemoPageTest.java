package com.wonday.farm.demo;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestMapping;

// /demo/farm-job-list 페이지 제공 선언. 컨트롤러 메서드를 직접 호출하고 애너테이션만 확인한다.
// 실제 프로필별 빈 등록·SecurityConfig의 permitAll 동작·CSRF·브라우저 렌더링은 검증하지 않는다(통합 검증 대상).
// SecurityConfig 확인은 소스 문자열 검사이며 실제 Security 체인의 동작을 입증하지 않는다.
// 화면 스크립트 동작은 user-web/docs/verification/2026-11-30-farm-job-list/farm-job-list-demo-page.test.mjs에서 본다.
@DisplayName("farm-demo 공고 조회 시연 준비 페이지 제공")
class FarmJobListDemoPageTest {
	@Test
	@DisplayName("farm-demo 프로필 컨트롤러만 제공, GET /demo/farm-job-list, HTML·no-store, 같은 이름의 번들 페이지 반환")
	void servesBundledPageOnlyInDemoProfile() throws Exception {
		assertThat(AuthDemoPage.class.getAnnotation(Profile.class).value()).containsExactly("farm-demo");
		var method = AuthDemoPage.class.getDeclaredMethod("farmJobListPage");
		var mapping = method.getAnnotation(GetMapping.class);
		assertThat(mapping.value()).containsExactly("/demo/farm-job-list");
		assertThat(mapping.path()).isEmpty();
		assertThat(mapping.produces()).containsExactly("text/html;charset=UTF-8");

		var response = new AuthDemoPage().farmJobListPage();
		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
		var page = response.getBody();
		assertThat(page).isNotNull();
		assertThat(page.exists()).isTrue();
		assertThat(page.getFilename()).isEqualTo("farm-job-list.html");
		String html = page.getContentAsString(StandardCharsets.UTF_8);
		assertThat(html).contains("<meta charset=\"utf-8\">", "실제 공고 목록·상세 확인용 시연 데이터",
			"기본 시연 공고 3개 준비", "다음 페이지 확인용 공고 25개 준비");
	}

	@Test
	@DisplayName("AuthDemoPage에서 /demo/farm-job-list를 다루는 메서드는 GET 하나뿐, 쓰기 매핑 없음")
	void onlyGetMappingForPage() {
		List<String> paths = Arrays.stream(AuthDemoPage.class.getDeclaredMethods())
			.flatMap(m -> Arrays.stream(new java.lang.annotation.Annotation[] {
				m.getAnnotation(GetMapping.class), m.getAnnotation(PostMapping.class), m.getAnnotation(PutMapping.class),
				m.getAnnotation(DeleteMapping.class), m.getAnnotation(PatchMapping.class), m.getAnnotation(RequestMapping.class) })
				.filter(a -> a != null).map(a -> a.annotationType().getSimpleName() + " " + String.join(",", values(a))))
			.filter(text -> text.contains("farm-job-list"))
			.toList();
		assertThat(paths).containsExactly("GetMapping /demo/farm-job-list");
	}

	@Test
	@DisplayName("[소스 검사] SecurityConfig의 새 허용은 farm-demo 블록 안 GET /demo/farm-job-list 한 줄, 공고 등록 API 허용 추가 없음")
	void securityConfigSourcePermitsOnlyDemoGetPage() throws Exception {
		String source = Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8);
		List<String> lines = source.lines().filter(line -> line.contains("farm-job-list")).map(String::strip).toList();
		assertThat(lines).containsExactly("auth.requestMatchers(HttpMethod.GET, \"/demo/farm-job-list\").permitAll();");

		int demoBlock = source.indexOf("if (environment.matchesProfiles(\"farm-demo\")) {");
		int line = source.indexOf("\"/demo/farm-job-list\"");
		int blockEnd = source.indexOf("\n\t\t\t\t}", demoBlock);
		assertThat(demoBlock).isPositive();
		assertThat(line).isGreaterThan(demoBlock).isLessThan(blockEnd);

		// 공고 등록 API(/api/job-postings)를 permitAll로 여는 문장이 없음
		assertThat(source.lines().filter(l -> l.contains("/api/job-postings") && l.contains("permitAll"))).isEmpty();
		// CSRF 예외 목록에 공고 등록·demo 페이지를 추가하지 않음
		assertThat(source.lines().filter(l -> l.contains("ignoringRequestMatchers") && (l.contains("job-postings") || l.contains("farm-job-list")))).isEmpty();
	}

	private static String[] values(java.lang.annotation.Annotation annotation) {
		try {
			return (String[]) annotation.annotationType().getMethod("value").invoke(annotation);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
}
