package com.wonday.insurance.banklink;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankHttpClient;
import com.wonday.insurance.banking.WonbankHttpResponse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.member.IdentityCipher;
import com.wonday.insurance.member.IdentityType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=insurance-test-token", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험 회원 원뱅킹 연결 API MySQL 통합 테스트")
class WonbankMemberLinkIntegrationTest {

	private static final String API = "/api/banking/member-link";
	private static final String REMOTE_API = "/api/internal/member-links";

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	// 형식 검증용 합성 값이며 실제 식별번호가 아니다.
	private static final String IDENTITY_NUMBER = "0000000000000";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private IdentityCipher identityCipher;

	@MockitoBean
	private WonbankHttpClient http;

	private long memberId;
	private long otherMemberId;

	private MockHttpSession memberSession;
	private MockHttpSession otherMemberSession;
	private MockHttpSession adminSession;

	private String customerRef;

	@BeforeEach
	void setUp() throws Exception {
		String suffix = UUID.randomUUID().toString();

		String workerLogin = "bank-worker-" + suffix;
		memberId = createMember(workerLogin, "WORKER", true);
		memberSession = login(workerLogin);

		String otherWorkerLogin = "bank-worker2-" + suffix;
		otherMemberId = createMember(otherWorkerLogin, "WORKER", true);
		otherMemberSession = login(otherWorkerLogin);

		String adminLogin = "bank-admin-" + suffix;
		createMember(adminLogin, "ADMIN", false);
		adminSession = login(adminLogin);

		customerRef = UUID.randomUUID().toString();
	}

	@Test
	@DisplayName("연결 전 조회는 외부 호출 없이 본인의 미연결 상태를 반환한다")
	void returnsUnlinkedState() throws Exception {
		mvc.perform(get(API).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberId").value(memberId))
			.andExpect(jsonPath("$.linked").value(false));

		assertThat(linkCount(memberId)).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("로그인 회원의 저장된 정보로 연결하고 UTC 저장 및 GMT+9 응답을 확인한다")
	void linksUsingStoredIdentity() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			String payload = invocation.getArgument(1);
			JsonNode request = objectMapper.readTree(payload);

			assertThat(request.get("externalMemberId").asString()).isEqualTo(Long.toString(memberId));
			assertThat(request.get("name").asString()).isEqualTo("Bank Test Member");
			assertThat(request.get("phone").asString()).isEqualTo("01000000000");
			assertThat(request.get("nationalityType").asString()).isEqualTo("DOMESTIC");
			assertThat(request.get("identityNumber").asString()).isEqualTo(IDENTITY_NUMBER);

			return success();
		});

		// 다른 회원 ID를 쿼리에 넣어도 로그인한 본인만 사용해야 한다.
		MvcResult result = mvc.perform(
				post(API).queryParam("memberId", Long.toString(otherMemberId)).session(memberSession).with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberId").value(memberId))
			.andExpect(jsonPath("$.linked").value(true))
			.andExpect(jsonPath("$.linkId").value(memberId))
			.andExpect(jsonPath("$.customerRef").value(customerRef))
			.andReturn();

		assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");

		assertThat(linkCount(memberId)).isEqualTo(1);
		assertThat(linkCount(otherMemberId)).isZero();

		JsonNode response = responseJson(result);

		OffsetDateTime linkedAt = OffsetDateTime.parse(response.get("linkedAt").asString());

		assertThat(linkedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		LocalDateTime storedUtc = jdbc.queryForObject("""
			select linked_at
			from wonbank_member_link
			where member_id = ?
			""", LocalDateTime.class, memberId);

		assertThat(linkedAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()).isEqualTo(storedUtc);

		assertThat(result.getResponse().getContentAsString()).doesNotContain(IDENTITY_NUMBER, "01000000000");
	}

	@Test
	@DisplayName("같은 연결을 반복 요청해도 한 행만 저장하고 최초 연결 시각을 유지한다")
	void repeatedRequestKeepsOneConnection() throws Exception {
		stubSuccess();

		JsonNode first = responseJson(link(memberSession));
		JsonNode second = responseJson(link(memberSession));

		assertThat(linkCount(memberId)).isEqualTo(1);

		assertThat(second.get("linkId")).isEqualTo(first.get("linkId"));
		assertThat(second.get("customerRef")).isEqualTo(first.get("customerRef"));
		assertThat(second.get("linkedAt")).isEqualTo(first.get("linkedAt"));

		OffsetDateTime firstVerified = OffsetDateTime.parse(first.get("lastVerifiedAt").asString());
		OffsetDateTime secondVerified = OffsetDateTime.parse(second.get("lastVerifiedAt").asString());

		assertThat(secondVerified).isAfterOrEqualTo(firstVerified);
	}

	@Test
	@DisplayName("다른 회원 조회는 기존 회원의 연결 정보를 반환하지 않는다")
	void isolatesMembers() throws Exception {
		stubSuccess();
		link(memberSession);

		clearInvocations(http);

		mvc.perform(get(API).session(otherMemberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberId").value(otherMemberId))
			.andExpect(jsonPath("$.linked").value(false));

		mvc.perform(get(API).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberId").value(memberId))
			.andExpect(jsonPath("$.linked").value(true))
			.andExpect(jsonPath("$.customerRef").value(customerRef));

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("같은 회원의 동시 연결 요청은 회원 잠금으로 직렬화하여 한 행만 저장한다")
	void concurrentRequestsCreateOneRow() throws Exception {
		CountDownLatch bothReachedHttp = new CountDownLatch(2);

		when(http.post(eq(REMOTE_API), anyString())).thenAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			bothReachedHttp.countDown();

			if (!bothReachedHttp.await(10, TimeUnit.SECONDS)) {
				throw new IllegalStateException("동시 HTTP 호출 대기 시간 초과");
			}

			return success();
		});

		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<MvcResult> first = executor.submit(() -> link(memberSession));
			Future<MvcResult> second = executor.submit(() -> link(memberSession));

			JsonNode firstBody = responseJson(first.get(20, TimeUnit.SECONDS));
			JsonNode secondBody = responseJson(second.get(20, TimeUnit.SECONDS));

			assertThat(firstBody.get("linkId")).isEqualTo(secondBody.get("linkId"));
			assertThat(firstBody.get("linkedAt")).isEqualTo(secondBody.get("linkedAt"));

			assertThat(linkCount(memberId)).isEqualTo(1);
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("외부 호출 중 회원 정보가 변경되면 연결 저장을 거절한다")
	void rejectsIdentityChangedDuringRemoteCall() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenAnswer(invocation -> {
			jdbc.update("""
				update member
				set phone = '01011111111'
				where id = ?
				""", memberId);

			return success();
		});

		mvc.perform(post(API).session(memberSession).with(csrf()))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MEMBER_INFORMATION_CHANGED"));

		assertThat(linkCount(memberId)).isZero();
	}

	@Test
	@DisplayName("외부 호출 중 근로자 권한이 해제되면 기존 세션으로 연결을 저장하지 못한다")
	void rejectsRoleChangedDuringRemoteCall() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenAnswer(invocation -> {
			jdbc.update("""
				update member
				set role = 'ADMIN'
				where id = ?
				""", memberId);

			return success();
		});

		mvc.perform(post(API).session(memberSession).with(csrf())).andExpect(status().isForbidden());

		assertThat(linkCount(memberId)).isZero();
	}

	@Test
	@DisplayName("응답 시간 초과는 504로 반환하고 확인되지 않은 연결을 저장하지 않는다")
	void returnsTimeoutWithoutSaving() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenThrow(new WonbankCommunicationException(Reason.TIMEOUT));

		mvc.perform(post(API).session(memberSession).with(csrf()))
			.andExpect(status().isGatewayTimeout())
			.andExpect(jsonPath("$.code").value("WONBANK_TIMEOUT"));

		assertThat(linkCount(memberId)).isZero();
	}

	@Test
	@DisplayName("원뱅킹 서버 토큰 오류는 사용자 인증 오류가 아닌 503으로 반환한다")
	void mapsRemoteAuthenticationFailure() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenReturn(new WonbankHttpResponse(401, ""));

		mvc.perform(post(API).session(memberSession).with(csrf()))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("WONBANK_AUTHENTICATION_FAILED"));

		assertThat(linkCount(memberId)).isZero();
	}

	@Test
	@DisplayName("다른 회원을 가리키는 원뱅킹 성공 응답은 502로 거절한다")
	void rejectsMismatchedResponse() throws Exception {
		String body = objectMapper.writeValueAsString(
			Map.of("linkId", memberId, "customerRef", customerRef, "serviceCode", "INSURANCE", "externalMemberId",
				Long.toString(otherMemberId)));

		when(http.post(eq(REMOTE_API), anyString())).thenReturn(new WonbankHttpResponse(200, body));

		mvc.perform(post(API).session(memberSession).with(csrf()))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.code").value("INVALID_WONBANK_RESPONSE"));

		assertThat(linkCount(memberId)).isZero();
	}

	@Test
	@DisplayName("본인확인 정보가 없는 회원은 외부 호출 전에 보완을 요구한다")
	void rejectsMissingIdentityBeforeRemoteCall() throws Exception {
		String loginId = "bank-incomplete-" + UUID.randomUUID();

		long incompleteId = createMember(loginId, "WORKER", false);

		MockHttpSession session = login(loginId);

		mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("MEMBER_IDENTITY_INCOMPLETE"));

		assertThat(linkCount(incompleteId)).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("관리자는 본인 계정으로 근로자 회원 연결 API를 사용할 수 없다")
	void rejectsAdministrator() throws Exception {
		mvc.perform(get(API).session(adminSession)).andExpect(status().isForbidden());

		mvc.perform(post(API).session(adminSession).with(csrf())).andExpect(status().isForbidden());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("비로그인 요청은 유효한 CSRF가 있어도 401로 거절한다")
	void rejectsAnonymous() throws Exception {
		mvc.perform(get(API)).andExpect(status().isUnauthorized());

		mvc.perform(post(API).with(csrf())).andExpect(status().isUnauthorized());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("로그인 회원도 CSRF 토큰 없이 연결을 생성할 수 없다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(post(API).session(memberSession)).andExpect(status().isForbidden());

		assertThat(linkCount(memberId)).isZero();
		verifyNoInteractions(http);
	}

	private void stubSuccess() {
		when(http.post(eq(REMOTE_API), anyString())).thenReturn(success());
	}

	private WonbankHttpResponse success() {
		return new WonbankHttpResponse(200, objectMapper.writeValueAsString(
			Map.of("linkId", memberId, "customerRef", customerRef, "serviceCode", "INSURANCE", "externalMemberId",
				Long.toString(memberId))));
	}

	private MvcResult link(MockHttpSession session) throws Exception {
		return mvc.perform(post(API).session(session).with(csrf()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.linked").value(true))
			.andReturn();
	}

	private JsonNode responseJson(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString());
	}

	private long linkCount(long ownerId) {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_member_link
			where member_id = ?
			""", Long.class, ownerId));
	}

	private long createMember(String loginId, String role, boolean completeIdentity) {
		long id = insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Bank Test Member', ?, 'DOMESTIC')
			""", loginId, PASSWORD_HASH, role);

		if (completeIdentity) {
			String ciphertext = identityCipher.encrypt(id, IdentityType.RESIDENT_REGISTRATION_NUMBER, IDENTITY_NUMBER);

			jdbc.update("""
				update member
				set phone = '01000000000',
				    identity_type = 'RESIDENT_REGISTRATION_NUMBER',
				    identity_number_ciphertext = ?
				where id = ?
				""", ciphertext, id);
		}

		return id;
	}

	private MockHttpSession login(String loginId) throws Exception {
		return Objects.requireNonNull((MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false));
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}
}