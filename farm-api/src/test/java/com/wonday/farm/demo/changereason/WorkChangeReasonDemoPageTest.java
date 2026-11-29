package com.wonday.farm.demo.changereason;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

// 정적 문자열 검사. 화면 동작은 보고서 폴더의 node 가짜 DOM 테스트가 확인한다.
// SecurityConfig 문자열은 선언일 뿐 실제 필터 체인 동작(익명 401·CSRF 403·hasRole·세션 격리)을 보장하지 않는다.
@DisplayName("farm-demo CHANGE-04 화면·메뉴·보안 선언 (정적)")
class WorkChangeReasonDemoPageTest {
	private static String resource(String name) throws Exception {
		return new ClassPathResource("demo/" + name).getContentAsString(StandardCharsets.UTF_8);
	}
	private static List<String> blockSelectors(String html) {
		Matcher style = Pattern.compile("<style\\b[^>]*>(.*?)</style>", Pattern.DOTALL).matcher(html);
		assertThat(style.find()).as("CSS 영역").isTrue();
		Pattern blockDisplay = Pattern.compile("(?:^|;)\\s*display\\s*:\\s*block\\s*(?:;|$)");
		return Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(style.group(1)).results()
			.filter(rule -> blockDisplay.matcher(rule.group(2)).find())
			.flatMap(rule -> Arrays.stream(rule.group(1).split(",")))
			.map(String::strip).toList();
	}

	@Test
	@DisplayName("화면 스크립트: 위험 API·웹 저장소·로그·Authorization·쿠키 미사용, no-referrer, 인라인 스크립트 1개, 외부 스크립트 없음")
	void page() throws Exception {
		String html = resource("farm-work-change-reason.html");
		Matcher matcher = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL).matcher(html);
		assertThat(matcher.find()).isTrue();
		String js = matcher.group(1);
		assertThat(matcher.find()).isFalse();
		assertThat(js).doesNotContain("innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(", "new Function",
			"localStorage", "sessionStorage", "indexedDB", "document.cookie", "console.", "Authorization", "setTimeout", "setInterval");
		assertThat(html).contains("<meta name=\"referrer\" content=\"no-referrer\">").doesNotContain("<script src");
		// 정식 API만 호출하고 demo 쓰기는 준비 1건뿐
		assertThat(js).contains("'/api/work-assignments/'+id+'/change'", "'/api/work-assignments/'+state.target+'/change/reason'",
			"'/demo/api/work-change-reason/fixtures'", "'/api/auth/csrf'");
	}

	@Test
	@DisplayName("로그인 메뉴: 사유 보완 링크 기본 숨김·고용주/근로자 표시, 기존 취소·조기 종료 링크 보존(선택자 순서 무관)")
	void loginLinks() throws Exception {
		String html = resource("farm-login.html");
		assertThat(html).contains(
			"<a href=\"/demo/work-change-reason\" id=\"change-reason-link\" hidden>",
			"document.querySelector('#change-reason-link').hidden = !['EMPLOYER', 'WORKER'].includes(account.role);",
			"<a href=\"/demo/work-cancellation\" id=\"cancellation-link\" hidden>",
			"document.querySelector('#cancellation-link').hidden = account.role !== 'EMPLOYER';",
			"<a href=\"/demo/work-early-end\" id=\"early-end-link\" hidden>",
			"document.querySelector('#early-end-link').hidden = account.role !== 'EMPLOYER';");
		assertThat(blockSelectors(html)).contains("#change-reason-link", "#cancellation-link", "#early-end-link");
		assertThat(html).contains("[hidden] { display: none !important; }");
	}

	@Test
	@DisplayName("SecurityConfig 선언: 화면 permitAll·준비 EMPLOYER는 farm-demo 블록, 정식 GET 두 역할·PUT EMPLOYER, CSRF 예외 없음, 403 JSON 분기")
	void security() throws Exception {
		String config = Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8);
		int demoStart = config.indexOf("environment.matchesProfiles(\"farm-demo\")");
		int commonStart = config.indexOf("auth.requestMatchers(HttpMethod.GET, \"/\", \"/api/auth/csrf\")");
		int denyAll = config.indexOf(".anyRequest().denyAll()");
		assertThat(demoStart).isPositive();
		assertThat(commonStart).isGreaterThan(demoStart);
		for (String line : new String[] {"auth.requestMatchers(HttpMethod.GET, \"/demo/work-change-reason\").permitAll();",
				"auth.requestMatchers(HttpMethod.POST, \"/demo/api/work-change-reason/fixtures\").hasRole(\"EMPLOYER\");"}) {
			int at = config.indexOf(line);
			assertThat(at).as(line).isGreaterThan(demoStart).isLessThan(commonStart);
			assertThat(config.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		for (String line : new String[] {".requestMatchers(HttpMethod.GET, \"/api/work-assignments/*/change\").hasAnyRole(\"EMPLOYER\", \"WORKER\")",
				".requestMatchers(HttpMethod.PUT, \"/api/work-assignments/*/change/reason\").hasRole(\"EMPLOYER\")"}) {
			int at = config.indexOf(line);
			assertThat(at).as(line).isGreaterThan(commonStart).isLessThan(denyAll);
			assertThat(config.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		assertThat(config).doesNotContain("\"/api/work-assignments/*/change\").permitAll()", "\"/api/work-assignments/*/change/reason\").permitAll()",
			"\"/api/work-assignments/*/change/reason\").hasAnyRole", "\"/demo/api/work-change-reason/fixtures\").permitAll()",
			"\"/demo/api/work-change-reason/fixtures\").hasAnyRole", "ignoringRequestMatchers", "csrf.disable", "csrf(AbstractHttpConfigurer::disable)");
		assertThat(config).contains(
			"{\\\"code\\\":\\\"EMPLOYER_ROLE_REQUIRED\\\",\\\"message\\\":\\\"고용주 계정만 본인 공고의 변경 사유를 보완할 수 있습니다.\\\"}",
			"{\\\"code\\\":\\\"FARM_ROLE_REQUIRED\\\",\\\"message\\\":\\\"고용주 또는 근로자 계정만 본인의 변경 기록을 조회할 수 있습니다.\\\"}",
			"request.getServletPath().matches(\"/api/work-assignments/[^/]+/change\")",
			"request.getServletPath().matches(\"/api/work-assignments/[^/]+/change/reason\")");
		Pattern get = Pattern.compile("/api/work-assignments/[^/]+/change");
		Pattern put = Pattern.compile("/api/work-assignments/[^/]+/change/reason");
		assertThat(get.matcher("/api/work-assignments/31/change").matches()).isTrue();
		assertThat(get.matcher("/api/work-assignments/31/change/reason").matches()).isFalse();
		assertThat(put.matcher("/api/work-assignments/31/change/reason").matches()).isTrue();
		assertThat(put.matcher("/api/work-assignments/31/change/reason/x").matches()).isFalse();
	}
}
