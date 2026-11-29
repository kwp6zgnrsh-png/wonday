package com.wonday.farm.demo.cancelall;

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
@DisplayName("farm-demo CHANGE-05 화면·메뉴·보안 선언 (정적)")
class WorkCancelAllDemoPageTest {
	private static String resource(String name) throws Exception {
		return new ClassPathResource("demo/" + name).getContentAsString(StandardCharsets.UTF_8);
	}
	// 선택자 순서·인접 관계·마지막 '{' 위치에 의존하지 않는다.
	private static List<String> blockSelectors(String html) {
		Matcher style = Pattern.compile("<style\\b[^>]*>(.*?)</style>", Pattern.DOTALL).matcher(html);
		assertThat(style.find()).as("CSS 영역").isTrue();
		Pattern block = Pattern.compile("(?:^|;)\\s*display\\s*:\\s*block\\s*(?:;|$)");
		return Pattern.compile("([^{}]+)\\{([^{}]*)\\}").matcher(style.group(1)).results()
			.filter(rule -> block.matcher(rule.group(2)).find())
			.flatMap(rule -> Arrays.stream(rule.group(1).split(","))).map(String::strip).toList();
	}

	@Test
	@DisplayName("화면 스크립트: 위험 API·웹 저장소·로그·Authorization 미사용, no-referrer, 인라인 1개·외부 스크립트 없음, 정식 API 경로 사용")
	void page() throws Exception {
		String html = resource("farm-work-cancel-all.html");
		Matcher m = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL).matcher(html);
		assertThat(m.find()).isTrue();
		String js = m.group(1);
		assertThat(m.find()).isFalse();
		assertThat(js).doesNotContain("innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(", "new Function",
			"localStorage", "sessionStorage", "indexedDB", "document.cookie", "console.", "Authorization", "setTimeout", "setInterval");
		assertThat(html).contains("<meta name=\"referrer\" content=\"no-referrer\">").doesNotContain("<script src");
		assertThat(js).contains("'/api/job-postings/'+choice.postingId+'/schedules/'+choice.workScheduleId+'/work-cancellations'",
			"route()+'/preview'", "'/api/auth/csrf'", "'Idempotency-Key'", "'/demo/api/work-cancel-all/fixtures'");
	}

	@Test
	@DisplayName("로그인 메뉴: 전체 취소 링크 기본 숨김·고용주만 표시·display:block 선택자 포함, 기존 취소·조기 종료·사유 보완 링크 보존")
	void loginLinks() throws Exception {
		String html = resource("farm-login.html");
		assertThat(html).contains(
			"<a href=\"/demo/work-cancel-all\" id=\"cancel-all-link\" hidden>",
			"document.querySelector('#cancel-all-link').hidden = account.role !== 'EMPLOYER';",
			"<a href=\"/demo/work-cancellation\" id=\"cancellation-link\" hidden>",
			"<a href=\"/demo/work-early-end\" id=\"early-end-link\" hidden>",
			"<a href=\"/demo/work-change-reason\" id=\"change-reason-link\" hidden>",
			"[hidden] { display: none !important; }");
		assertThat(blockSelectors(html)).contains("#cancel-all-link", "#cancellation-link", "#early-end-link", "#change-reason-link");
		assertThat(html.indexOf("id=\"cancel-all-link\"")).isEqualTo(html.lastIndexOf("id=\"cancel-all-link\""));
	}

	@Test
	@DisplayName("SecurityConfig 선언: 화면 permitAll·준비/명단 변경 EMPLOYER는 farm-demo 블록, 정식 GET·POST EMPLOYER, CSRF 예외 없음, 403 JSON 분기")
	void security() throws Exception {
		String config = Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8);
		int demo = config.indexOf("environment.matchesProfiles(\"farm-demo\")");
		int common = config.indexOf("auth.requestMatchers(HttpMethod.GET, \"/\", \"/api/auth/csrf\")");
		int deny = config.indexOf(".anyRequest().denyAll()");
		assertThat(demo).isPositive();
		assertThat(common).isGreaterThan(demo);
		String compact = config.replaceAll("\\s+", " ");
		int demoC = compact.indexOf("environment.matchesProfiles(\"farm-demo\")");
		int commonC = compact.indexOf("auth.requestMatchers(HttpMethod.GET, \"/\", \"/api/auth/csrf\")");
		int denyC = compact.indexOf(".anyRequest().denyAll()");
		for (String line : List.of("auth.requestMatchers(HttpMethod.GET, \"/demo/work-cancel-all\").permitAll();",
				"auth.requestMatchers(HttpMethod.POST, \"/demo/api/work-cancel-all/fixtures\", \"/demo/api/work-cancel-all/fixtures/*/schedules/*/pending\", \"/demo/api/work-cancel-all/fixtures/*/schedules/*/selection\").hasRole(\"EMPLOYER\");")) {
			int at = compact.indexOf(line);
			assertThat(at).as(line).isGreaterThan(demoC).isLessThan(commonC);
			assertThat(compact.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		for (String line : List.of(".requestMatchers(HttpMethod.GET, \"/api/job-postings/*/schedules/*/work-cancellations/preview\").hasRole(\"EMPLOYER\")",
				".requestMatchers(HttpMethod.POST, \"/api/job-postings/*/schedules/*/work-cancellations\").hasRole(\"EMPLOYER\")")) {
			int at = compact.indexOf(line);
			assertThat(at).as(line).isGreaterThan(commonC).isLessThan(denyC);
			assertThat(compact.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		assertThat(config).doesNotContain("work-cancellations\").permitAll()", "work-cancellations/preview\").permitAll()",
			"work-cancel-all/fixtures\").permitAll()", "ignoringRequestMatchers", "csrf.disable", "csrf(AbstractHttpConfigurer::disable)");
		assertThat(config).contains("{\\\"code\\\":\\\"EMPLOYER_ROLE_REQUIRED\\\",\\\"message\\\":\\\"고용주 본인 공고의 날짜 작업만 전체 취소할 수 있습니다.\\\"}",
			"\"/api/job-postings/[^/]+/schedules/[^/]+/work-cancellations/preview\"", "\"/api/job-postings/[^/]+/schedules/[^/]+/work-cancellations\"");
		Pattern post = Pattern.compile("/api/job-postings/[^/]+/schedules/[^/]+/work-cancellations");
		assertThat(post.matcher("/api/job-postings/101/schedules/201/work-cancellations").matches()).isTrue();
		assertThat(post.matcher("/api/job-postings/101/schedules/201/work-cancellations/preview").matches()).isFalse();
		Pattern roster = Pattern.compile("/demo/api/work-cancel-all/fixtures/[^/]+/schedules/[^/]+/(pending|selection)");
		assertThat(roster.matcher("/demo/api/work-cancel-all/fixtures/1/schedules/2/pending").matches()).isTrue();
		assertThat(roster.matcher("/demo/api/work-cancel-all/fixtures/1/schedules/2/other").matches()).isFalse();
		assertThat(deny).isGreaterThan(common);
	}
}
