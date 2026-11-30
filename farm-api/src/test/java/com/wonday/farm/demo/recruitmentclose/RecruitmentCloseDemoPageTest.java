package com.wonday.farm.demo.recruitmentclose;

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
@DisplayName("farm-demo WORK-05 화면·메뉴·보안 선언 (정적)")
class RecruitmentCloseDemoPageTest {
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
	@DisplayName("화면 스크립트: 위험 API·웹 저장소·로그·Authorization·타이머 미사용, no-referrer, 인라인 1개·외부 스크립트 없음, 정식 WORK-05 경로")
	void page() throws Exception {
		String html = resource("farm-recruitment-close.html");
		Matcher m = Pattern.compile("<script>(.*?)</script>", Pattern.DOTALL).matcher(html);
		assertThat(m.find()).isTrue();
		String js = m.group(1);
		assertThat(m.find()).isFalse();
		assertThat(js).doesNotContain("innerHTML", "outerHTML", "insertAdjacentHTML", "document.write", "eval(", "new Function",
			"localStorage", "sessionStorage", "indexedDB", "document.cookie", "console.", "Authorization", "setTimeout", "setInterval");
		assertThat(html).contains("<meta name=\"referrer\" content=\"no-referrer\">").doesNotContain("<script src");
		assertThat(js).contains("'/api/job-postings/'+choice.postingId+'/schedules/'+choice.workScheduleId+'/recruitment-close'",
			"route()+'/preview'", "'/api/auth/csrf'", "'Idempotency-Key'", "'/demo/api/recruitment-close/fixtures'",
			"'/demo/api/recruitment-close/postings/'", "'/history'");
		assertThat(js).doesNotContain("/work-cancellations");
	}

	@Test
	@DisplayName("로그인 메뉴: 모집 마감 링크 기본 숨김·고용주만 표시·display:block 선택자 포함, 기존 링크·표시 조건 보존")
	void loginLinks() throws Exception {
		String html = resource("farm-login.html");
		assertThat(html).contains(
			"<a href=\"/demo/recruitment-close\" id=\"recruitment-close-link\" hidden>",
			"document.querySelector('#recruitment-close-link').hidden = account.role !== 'EMPLOYER';",
			"<a href=\"/demo/work-cancel-all\" id=\"cancel-all-link\" hidden>",
			"document.querySelector('#cancel-all-link').hidden = account.role !== 'EMPLOYER';",
			"<a href=\"/demo/work-cancellation\" id=\"cancellation-link\" hidden>",
			"<a href=\"/demo/work-early-end\" id=\"early-end-link\" hidden>",
			"<a href=\"/demo/work-change-reason\" id=\"change-reason-link\" hidden>",
			"document.querySelector('#change-reason-link').hidden = !['EMPLOYER', 'WORKER'].includes(account.role);",
			"[hidden] { display: none !important; }");
		assertThat(blockSelectors(html)).contains("#recruitment-close-link", "#cancel-all-link", "#cancellation-link", "#early-end-link", "#change-reason-link");
		assertThat(html.indexOf("id=\"recruitment-close-link\"")).isEqualTo(html.lastIndexOf("id=\"recruitment-close-link\""));
		assertThat(html.indexOf("'#recruitment-close-link'")).isEqualTo(html.lastIndexOf("'#recruitment-close-link'"));
	}

	@Test
	@DisplayName("SecurityConfig 선언: 화면 permitAll·준비/명단/이력 EMPLOYER는 farm-demo 블록, 정식 GET·POST EMPLOYER, CSRF 예외 없음, 403 JSON 분기")
	void security() throws Exception {
		String config = Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8);
		String compact = config.replaceAll("\\s+", " ");
		int demoC = compact.indexOf("environment.matchesProfiles(\"farm-demo\")");
		int commonC = compact.indexOf("auth.requestMatchers(HttpMethod.GET, \"/\", \"/api/auth/csrf\")");
		int denyC = compact.indexOf(".anyRequest().denyAll()");
		assertThat(demoC).isPositive();
		assertThat(commonC).isGreaterThan(demoC);
		assertThat(denyC).isGreaterThan(commonC);
		for (String line : List.of("auth.requestMatchers(HttpMethod.GET, \"/demo/recruitment-close\").permitAll();",
				"auth.requestMatchers(HttpMethod.GET, \"/demo/api/recruitment-close/postings/*/schedules/*/history\").hasRole(\"EMPLOYER\");",
				"auth.requestMatchers(HttpMethod.POST, \"/demo/api/recruitment-close/fixtures\", \"/demo/api/recruitment-close/fixtures/*/schedules/*/pending\", \"/demo/api/recruitment-close/fixtures/*/schedules/*/selection\").hasRole(\"EMPLOYER\");")) {
			int at = compact.indexOf(line);
			assertThat(at).as(line).isGreaterThan(demoC).isLessThan(commonC);
			assertThat(compact.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		for (String line : List.of(".requestMatchers(HttpMethod.GET, \"/api/job-postings/*/schedules/*/recruitment-close/preview\").hasRole(\"EMPLOYER\")",
				".requestMatchers(HttpMethod.POST, \"/api/job-postings/*/schedules/*/recruitment-close\").hasRole(\"EMPLOYER\")")) {
			int at = compact.indexOf(line);
			assertThat(at).as(line).isGreaterThan(commonC).isLessThan(denyC);
			assertThat(compact.indexOf(line, at + 1)).as("중복 " + line).isEqualTo(-1);
		}
		// 화면 경로 /demo/recruitment-close의 permitAll은 허용 대상이므로, 정식 API·데모 데이터 API 경로만 금지한다.
		assertThat(config).doesNotContain("schedules/*/recruitment-close\").permitAll()", "recruitment-close/preview\").permitAll()",
			"recruitment-close/fixtures\").permitAll()", "/history\").permitAll()", "/pending\").permitAll()", "/selection\").permitAll()",
			"ignoringRequestMatchers", "csrf.disable", "csrf(AbstractHttpConfigurer::disable)");
		assertThat(config.split("recruitment-close\"\\)\\.permitAll\\(\\)", -1)).as("permitAll은 화면 경로 1곳뿐").hasSize(2);
		assertThat(compact).contains("\"/demo/recruitment-close\").permitAll()");
		assertThat(config).contains("{\\\"code\\\":\\\"EMPLOYER_ROLE_REQUIRED\\\",\\\"message\\\":\\\"고용주 본인 공고의 모집만 마감할 수 있습니다.\\\"}",
			"\"/api/job-postings/[^/]+/schedules/[^/]+/recruitment-close/preview\"", "\"/api/job-postings/[^/]+/schedules/[^/]+/recruitment-close\"",
			"\"/demo/api/recruitment-close/postings/[^/]+/schedules/[^/]+/history\"",
			"\"/demo/api/recruitment-close/fixtures/[^/]+/schedules/[^/]+/(pending|selection)\"");
		// 403 JSON 분기의 정규식이 의도한 경로만 맞는지(문자열 정규식 자체 확인)
		Pattern post = Pattern.compile("/api/job-postings/[^/]+/schedules/[^/]+/recruitment-close");
		assertThat(post.matcher("/api/job-postings/101/schedules/201/recruitment-close").matches()).isTrue();
		assertThat(post.matcher("/api/job-postings/101/schedules/201/recruitment-close/preview").matches()).isFalse();
		Pattern history = Pattern.compile("/demo/api/recruitment-close/postings/[^/]+/schedules/[^/]+/history");
		assertThat(history.matcher("/demo/api/recruitment-close/postings/1/schedules/2/history").matches()).isTrue();
		assertThat(history.matcher("/demo/api/recruitment-close/postings/1/schedules/2/history/x").matches()).isFalse();
		// 전용 403 분기는 CSRF 예외를 제외한다(CSRF 실패는 기존 응답)
		int branch = compact.indexOf("recruitment-close/preview\"))");
		assertThat(branch).isPositive();
		int csrf = compact.indexOf("&& !(exception instanceof CsrfException)", branch);
		int write = compact.indexOf("고용주 본인 공고의 모집만 마감할 수 있습니다.", branch);
		assertThat(csrf).isPositive().isLessThan(write);
	}
}
