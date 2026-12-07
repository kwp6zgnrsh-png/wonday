package com.wonday.farm.banking.callback.api;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;
import com.wonday.farm.banking.callback.service.WonbankCallbackReceiveService;
import com.wonday.farm.testsupport.MySqlTestDatabase;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = {"farm.wonbank.enabled=false", "farm.wonbank.salary-payment.background-enabled=false",
	"farm.wonbank.callback.processing-enabled=false"})
@AutoConfigureMockMvc
@Import(MySqlTestDatabase.class)
@DisplayName("원뱅킹 콜백 HTTP 보안 통합 테스트")
class WonbankCallbackApiIntegrationTest {

	private static final String URL = "/api/internal/wonbank/transaction-events";

	private static final String TOKEN = "callback-integration-token";

	private static final String EVENT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private WonbankCallbackJson json;

	@MockitoBean
	private WonbankCallbackReceiveService callbacks;

	private String payload;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("farm.identity.encryption-key", () -> key(11));
		registry.add("farm.identity.hmac-key", () -> key(12));
		registry.add("farm.wonbank.request-hmac-key", () -> key(13));
		registry.add("farm.salary-account.encryption-key", () -> key(14));
		registry.add("farm.wonbank.callback-token", () -> TOKEN);
	}

	@BeforeEach
	void setUp() {
		SecurityContextHolder.clearContext();

		OffsetDateTime time = OffsetDateTime.parse("2026-12-07T12:00:00+09:00");

		payload = json.encode(new WonbankTransactionSucceededEvent(1, EVENT_REF, "TRANSACTION_SUCCEEDED", time, "FARM",
			"bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "SALARY", "salary:31", "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
			"dddddddd-dddd-4ddd-8ddd-dddddddddddd", 120_000L, "KRW", "SUCCEEDED", time));
	}

	@AfterEach
	void cleanUp() {
		SecurityContextHolder.clearContext();
	}

	@Test
	@DisplayName("유효한 서버 토큰은 CSRF 없이 수신하고 본문 없는 204를 반환한다")
	void receivesWithoutCsrf() throws Exception {
		mvc.perform(request().header("Authorization", "Bearer " + TOKEN))
			.andExpect(status().isNoContent())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(header().doesNotExist("Set-Cookie"))
			.andExpect(content().string(""))
			.andExpect(result -> assertThat(result.getRequest().getSession(false)).isNull());

		verify(callbacks).receive(EVENT_REF, payload);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"Basic test", "Bearer invalid-token", "Bearer ", "Bearer callback-integration-token "})
	@DisplayName("없거나 잘못된 인증 헤더는 401로 거절한다")
	void rejectsInvalidAuthorization(String authorization) throws Exception {
		MockHttpServletRequestBuilder request = request();

		if (authorization != null) {
			request.header("Authorization", authorization);
		}

		mvc.perform(request)
			.andExpect(status().isUnauthorized())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("Authorization 헤더가 중복되면 거절한다")
	void rejectsDuplicateAuthorization() throws Exception {
		mvc.perform(request().header("Authorization", "Bearer " + TOKEN, "Bearer " + TOKEN))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("농업 로그인 세션만으로는 콜백을 호출할 수 없다")
	void rejectsBrowserSessionWithoutToken() throws Exception {
		SecurityContext context = SecurityContextHolder.createEmptyContext();

		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("farm-employer", null,
			List.of(new SimpleGrantedAuthority("ROLE_EMPLOYER"))));

		MockHttpSession session = new MockHttpSession();

		session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);

		mvc.perform(request().session(session))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("콜백 인증 정보에는 원문 토큰을 보관하지 않는다")
	void excludesTokenFromAuthentication() throws Exception {
		doAnswer(invocation -> {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

			assertThat(authentication).isNotNull();
			assertThat(authentication.getPrincipal()).isEqualTo("wonbank-callback");
			assertThat(authentication.getCredentials()).isNull();
			assertThat(authentication.getAuthorities()).extracting(authority -> authority.getAuthority())
				.containsExactly("WONBANK_CALLBACK");

			return null;
		}).when(callbacks).receive(anyString(), anyString());

		mvc.perform(request().header("Authorization", "Bearer " + TOKEN)).andExpect(status().isNoContent());
	}

	@Test
	@DisplayName("이벤트 키 헤더가 없으면 400으로 거절한다")
	void rejectsMissingEventKey() throws Exception {
		mvc.perform(post(URL).header("Authorization", "Bearer " + TOKEN)
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CALLBACK"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("이벤트 키 헤더가 중복되면 400으로 거절한다")
	void rejectsDuplicateEventKey() throws Exception {
		mvc.perform(request().header("Authorization", "Bearer " + TOKEN).header("Idempotency-Key", EVENT_REF))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CALLBACK"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("지원하지 않는 Content-Type은 저장 전에 415로 거절한다")
	void rejectsUnsupportedContentType() throws Exception {
		mvc.perform(request().header("Authorization", "Bearer " + TOKEN).contentType(MediaType.TEXT_PLAIN))
			.andExpect(status().isUnsupportedMediaType())
			.andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));

		verifyNoInteractions(callbacks);
	}

	@Test
	@DisplayName("저장 실패는 성공 응답 대신 503을 반환한다")
	void returnsUnavailableWhenStorageFails() throws Exception {
		doThrow(new DataAccessResourceFailureException("저장소 연결 실패")).when(callbacks).receive(EVENT_REF, payload);

		mvc.perform(request().header("Authorization", "Bearer " + TOKEN))
			.andExpect(status().isServiceUnavailable())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("CALLBACK_STORAGE_UNAVAILABLE"));
	}

	@Test
	@DisplayName("같은 이벤트 ID의 내용 충돌은 409로 반환한다")
	void returnsConflictForDifferentContent() throws Exception {
		doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "이벤트 내용 충돌")).when(callbacks)
			.receive(EVENT_REF, payload);

		mvc.perform(request().header("Authorization", "Bearer " + TOKEN))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CALLBACK_EVENT_CONFLICT"));
	}

	@Test
	@DisplayName("본문 없는 204 응답은 XML Accept에도 정상 수신 처리한다")
	void acceptsAnyResponseFormatForNoContent() throws Exception {
		mvc.perform(request().header("Authorization", "Bearer " + TOKEN).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNoContent())
			.andExpect(content().string(""));

		verify(callbacks).receive(EVENT_REF, payload);
	}

	private MockHttpServletRequestBuilder request() {
		return post(URL).header("Idempotency-Key", EVENT_REF).contentType(MediaType.APPLICATION_JSON).content(payload);
	}

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}