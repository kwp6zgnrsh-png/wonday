package com.wonday.farm.insurance.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;

import com.wonday.farm.auth.FarmPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc에 principal을 SecurityContext로 직접 넣는다.
// 실제 Security 체인의 인증·hasRole·세션 격리는 이 테스트의 검증 범위가 아니다.
@DisplayName("InsuranceStatusApi 응답 형식과 오류 변환 (standalone MockMvc)")
class InsuranceStatusApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String SECRET = "jdbc:mysql://10.0.0.5/farm_db password=s3cr3t fake-farm-to-insurance-token";
	private final InsuranceStatusService service = mock(InsuranceStatusService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new InsuranceStatusApi(service))
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	@ParameterizedTest(name = "{0}")
	@EnumSource(InsuranceEnrollmentStatus.class)
	@DisplayName("정상: 200, no-store, JSON, 본문은 status 하나뿐")
	void success(InsuranceEnrollmentStatus status) throws Exception {
		signInAs(7L);
		given(service.findMine(7L)).willReturn(status);

		var response = call();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(response.getContentType()).startsWith("application/json");
		JsonNode body = JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
		assertThat(body.propertyNames()).containsExactly("status");
		assertThat(body.get("status").asString()).isEqualTo(status.name());
		verify(service).findMine(7L);
	}

	@Test
	@DisplayName("요청 파라미터의 memberId·workerId로 조회 대상을 바꾸지 못하고 principal ID만 사용")
	void principalOnly() throws Exception {
		signInAs(7L);
		given(service.findMine(7L)).willReturn(InsuranceEnrollmentStatus.INSURED);

		var response = mvc.perform(get("/api/me/insurance-status").param("memberId", "99").param("workerId", "99"))
			.andReturn().getResponse();
		assertThat(response.getStatus()).isEqualTo(200);
		verify(service).findMine(7L);
	}

	@Test
	@DisplayName("principal 없음: 401 AUTHENTICATION_REQUIRED, no-store, 서비스 호출 없음")
	void unauthenticated() throws Exception {
		expectError(401, "AUTHENTICATION_REQUIRED");
		verifyNoInteractions(service);
	}

	@Test
	@DisplayName("서비스 접근 거절: 403 WORKER_ROLE_REQUIRED, no-store")
	void forbidden() throws Exception {
		signInAs(8L);
		given(service.findMine(8L)).willThrow(new AccessDeniedException(SECRET));
		expectError(403, "WORKER_ROLE_REQUIRED");
	}

	static Stream<RuntimeException> unavailableErrors() {
		return Stream.of(new InsuranceStatusException(), new DataAccessResourceFailureException(SECRET),
			new CannotCreateTransactionException(SECRET));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("unavailableErrors")
	@DisplayName("원격 조회 실패·DB·트랜잭션 오류: 503 INSURANCE_STATUS_UNAVAILABLE, 내부 정보 미노출")
	void unavailable(RuntimeException error) throws Exception {
		signInAs(7L);
		given(service.findMine(anyLong())).willThrow(error);
		expectError(503, "INSURANCE_STATUS_UNAVAILABLE");
	}

	private static void signInAs(long id) {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(id);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}

	private MockHttpServletResponse call() throws Exception {
		var response = mvc.perform(get("/api/me/insurance-status")).andReturn().getResponse();
		response.setCharacterEncoding("UTF-8");
		return response;
	}

	private void expectError(int status, String code) throws Exception {
		var response = call();
		assertThat(response.getStatus()).isEqualTo(status);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		String raw = response.getContentAsString(StandardCharsets.UTF_8);
		JsonNode body = JSON.readTree(raw);
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("code", "message");
		assertThat(body.get("code").asString()).isEqualTo(code);
		assertThat(body.get("message").asString()).isNotBlank();
		assertThat(body.has("status")).isFalse();
		assertThat(raw).doesNotContain("s3cr3t", "jdbc:", "fake-farm-to-insurance-token", "Exception", "Bearer", "INSURED");
	}
}
