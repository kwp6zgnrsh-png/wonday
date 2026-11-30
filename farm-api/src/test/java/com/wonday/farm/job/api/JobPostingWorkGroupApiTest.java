package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.dto.CreateJobPostingResponse;
import com.wonday.farm.job.exception.JobPostingErrorHandler;
import com.wonday.farm.job.service.JobPostingService;
import com.wonday.farm.job.testsupport.JobPostingRequests;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

// standalone MockMvc: 실제 JobPostingApi + JobPostingErrorHandler + Bean Validation, 서비스는 mock.
// 실제 Security 체인·CSRF·SecurityConfig 권한은 검증하지 않는다.
@DisplayName("공고 등록 API의 workGroupId 400 변환 (standalone MockMvc)")
class JobPostingWorkGroupApiTest {
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private final JobPostingService service = mock(JobPostingService.class);
	private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new JobPostingApi(service))
		.setControllerAdvice(new JobPostingErrorHandler())
		.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();

	@BeforeEach
	void signedIn() {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(42L);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
	}

	@AfterEach
	void clear() { SecurityContextHolder.clearContext(); }

	private MockHttpServletResponse post(String body) throws Exception {
		var response = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/job-postings").contentType(MediaType.APPLICATION_JSON).content(body))
			.andReturn().getResponse();
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		return response;
	}
	private static String withGroup(String json) {
		Map<String, Object> body = JobPostingRequests.valid();
		body.remove("workGroupId");
		String text = JobPostingRequests.json(body);
		return json == null ? text : text.substring(0, text.length() - 1) + ",\"workGroupId\":" + json + "}";
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(strings = {"OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
		"FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"})
	@DisplayName("여섯 허용값은 201, 서비스에 그대로 전달")
	void allowed(String value) throws Exception {
		given(service.create(eq(42L), any())).willReturn(new CreateJobPostingResponse(7L, 42L, 2, List.of()));
		assertThat(post(withGroup("\"" + value + "\"")).getStatus()).isEqualTo(201);
		var request = ArgumentCaptor.forClass(CreateJobPostingRequest.class);
		verify(service).create(eq(42L), request.capture());
		assertThat(request.getValue().workGroupId()).isEqualTo(value);
	}

	@ParameterizedTest(name = "workGroupId={0}")
	@ValueSource(strings = {"<missing>", "null", "\"\"", "\"  \"", "\"open_field_harvest\"", "\" OPEN_FIELD_HARVEST\"",
		"\"OPEN_FIELD_HARVEST \"", "\"UNKNOWN\""})
	@DisplayName("누락·null·빈 값·공백·소문자·앞뒤 공백·허용값 외 → 400 INVALID_JOB_POSTING(field=workGroupId), 서비스 호출 없음")
	void invalidString(String value) throws Exception {
		var response = post(withGroup(value.equals("<missing>") ? null : value));
		assertThat(response.getStatus()).isEqualTo(400);
		JsonNode body = JSON.readTree(response.getContentAsString());
		assertThat(body.get("code").asString()).isEqualTo("INVALID_JOB_POSTING");
		assertThat(body.get("field").asString()).isEqualTo("workGroupId");
		verifyNoInteractions(service);
	}

	@ParameterizedTest(name = "workGroupId={0}")
	@ValueSource(strings = {"1", "true", "[\"OPEN_FIELD_HARVEST\"]", "{}"})
	@DisplayName("숫자·boolean·배열·객체 → 400 INVALID_REQUEST_BODY, 서비스 호출 없음")
	void nonString(String value) throws Exception {
		var response = post(withGroup(value));
		assertThat(response.getStatus()).isEqualTo(400);
		assertThat(JSON.readTree(response.getContentAsString()).get("code").asString()).isEqualTo("INVALID_REQUEST_BODY");
		verifyNoInteractions(service);
	}
}
