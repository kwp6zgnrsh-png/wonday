package com.wonday.farm.insurance.status;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

// HttpClient 설정은 실제 객체로 확인한다.
// SecurityConfig·application.yaml·애너테이션 확인은 정적(source-only) 확인이며 실제 Security 체인·설정 바인딩 검증이 아니다.
@DisplayName("InsuranceStatusConfig와 설정 분리 (HttpClient 실객체 + 정적 확인)")
class InsuranceStatusConfigTest {

	@Test
	@DisplayName("HttpClient: 연결 제한 2초, 리다이렉트 금지, CookieHandler 없음")
	void httpClient() {
		HttpClient client = new InsuranceStatusConfig().insuranceStatusHttpClient();

		assertThat(client.connectTimeout()).contains(Duration.ofSeconds(2));
		assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
		assertThat(client.cookieHandler()).isEmpty();
		assertThat(client.authenticator()).isEmpty();
	}

	@Test
	@DisplayName("빈 이름과 클라이언트 @Qualifier가 같아 전용 HttpClient를 주입")
	void dedicatedBean() throws Exception {
		Method bean = InsuranceStatusConfig.class.getDeclaredMethod("insuranceStatusHttpClient");
		assertThat(bean.getAnnotation(Bean.class).value()).containsExactly("farmInsuranceStatusHttpClient");

		Constructor<?> constructor = InsuranceStatusClient.class.getConstructors()[0];
		Qualifier qualifier = constructor.getParameters()[0].getAnnotation(Qualifier.class);
		assertThat(qualifier.value()).isEqualTo("farmInsuranceStatusHttpClient");
	}

	@Test
	@DisplayName("클라이언트 설정명은 farm.insurance-status.* 이며 반대 방향 farm.insurance.service-token을 쓰지 않음 (정적)")
	void clientPropertyNames() {
		Constructor<?> constructor = InsuranceStatusClient.class.getConstructors()[0];
		String[] values = Arrays.stream(constructor.getParameters())
			.map(parameter -> parameter.getAnnotation(Value.class)).filter(value -> value != null).map(Value::value)
			.toArray(String[]::new);

		assertThat(values).containsExactly("${farm.insurance-status.base-url:http://127.0.0.1:8080}",
			"${farm.insurance-status.service-token:}");
		assertThat(String.join(" ", values)).doesNotContain("farm.insurance.service-token", "FARM_API_SERVICE_TOKEN");
	}

	@Test
	@DisplayName("application.yaml: 농업→보험 토큰과 보험→농업 토큰이 다른 설정·환경 변수로 분리 (정적)")
	void yamlSeparation() throws Exception {
		String yaml = Files.readString(Path.of("src/main/resources/application.yaml"), StandardCharsets.UTF_8)
			.replace("\r\n", "\n");

		assertThat(yaml).contains("insurance-status:\n    base-url: ${FARM_INSURANCE_API_BASE_URL:http://127.0.0.1:8080}\n"
			+ "    service-token: ${FARM_TO_INSURANCE_SERVICE_TOKEN:}");
		assertThat(yaml).contains("insurance:\n    service-token: ${FARM_API_SERVICE_TOKEN:}");
		assertThat(yaml.split("FARM_TO_INSURANCE_SERVICE_TOKEN", -1)).hasSize(2);
	}

	@Test
	@DisplayName("공개 조회 경로는 GET /api/me/insurance-status 하나이고 SecurityConfig에서 WORKER로 제한 선언 (정적)")
	void routeAndRoleDeclaration() throws Exception {
		RequestMapping mapping = InsuranceStatusApi.class.getAnnotation(RequestMapping.class);
		assertThat(mapping.value()).containsExactly("/api/me/insurance-status");
		Method status = Arrays.stream(InsuranceStatusApi.class.getDeclaredMethods())
			.filter(method -> method.isAnnotationPresent(GetMapping.class)).findFirst().orElseThrow();
		assertThat(status.getAnnotation(GetMapping.class).value()).isEmpty();
		assertThat(Arrays.stream(InsuranceStatusApi.class.getDeclaredMethods())
			.filter(method -> Arrays.stream(method.getAnnotations()).anyMatch(annotation ->
				annotation.annotationType().getSimpleName().endsWith("Mapping"))).count()).isEqualTo(1);

		String security = Files.readString(Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"), StandardCharsets.UTF_8)
			.replace("\r\n", "\n");
		assertThat(security.replaceAll("\\s*\\R\\s*", "")).contains(".requestMatchers(HttpMethod.GET, \"/api/me/insurance-status\").hasRole(\"WORKER\")");
		assertThat(security.split("/api/me/insurance-status", -1)).hasSize(2);
	}
}
