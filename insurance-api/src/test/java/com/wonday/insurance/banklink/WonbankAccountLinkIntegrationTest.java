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
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=insurance-account-test-token", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험 원뱅킹 계좌 연결 API MySQL 통합 테스트")
class WonbankAccountLinkIntegrationTest {

	private static final String API = "/api/banking/accounts";

	private static final String REMOTE_API = "/api/internal/account-grants/verify";

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	// 실제 계좌가 아닌 테스트 전용 합성 참조값이다.
	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String PREMIUM_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String PAYOUT_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String PREMIUM = "PREMIUM_PAYMENT";
	private static final String PAYOUT = "PAYOUT_RECEIVE";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private WonbankMemberLinkRepository memberLinks;

	@Autowired
	private Clock clock;

	@MockitoBean
	private WonbankHttpClient http;

	private long memberId;
	private long otherMemberId;

	private MockHttpSession memberSession;
	private MockHttpSession otherSession;
	private MockHttpSession adminSession;

	@BeforeEach
	void setUp() throws Exception {
		String suffix = UUID.randomUUID().toString();

		String loginId = "account-worker-" + suffix;
		memberId = createMember(loginId, "WORKER");
		memberSession = login(loginId);

		String otherLogin = "account-other-" + suffix;
		otherMemberId = createMember(otherLogin, "WORKER");
		otherSession = login(otherLogin);

		String adminLogin = "account-admin-" + suffix;
		createMember(adminLogin, "ADMIN");
		adminSession = login(adminLogin);

		// 원뱅킹 고객 연결을 마친 상태를 준비한다.
		memberLinks.saveAndFlush(WonbankMemberLink.confirmed(memberId,
			new WonbankMemberLinkResponse(memberId, CUSTOMER_REF, "INSURANCE", Long.toString(memberId)),
			nowUtc().minusDays(1)));
	}

	@Test
	@DisplayName("계좌 설정이 없으면 빈 JSON 배열을 반환한다")
	void returnsEmptyArray() throws Exception {
		mvc.perform(get(API).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$").isEmpty());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("원격 호출은 트랜잭션 밖에서 수행하고 검증된 계좌를 저장한다")
	void connectsAccount() throws Exception {
		stubSuccess();

		MvcResult result = connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.purpose").value(PREMIUM))
			.andExpect(jsonPath("$.accountRef").value(ACCOUNT_REF))
			.andExpect(jsonPath("$.grantRef").value(PREMIUM_GRANT))
			.andReturn();

		assertThat(settingCount(memberId)).isEqualTo(1);

		JsonNode response = read(result);
		OffsetDateTime linkedAt = OffsetDateTime.parse(response.get("linkedAt").asString());

		assertThat(linkedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		LocalDateTime storedUtc = jdbc.queryForObject("""
			select linked_at
			from wonbank_account_link
			where member_id = ? and purpose = ?
			""", LocalDateTime.class, memberId, PREMIUM);

		assertThat(linkedAt.toInstant()).isEqualTo(Objects.requireNonNull(storedUtc).toInstant(ZoneOffset.UTC));

		Long localMemberLinkId = jdbc.queryForObject("""
			select id
			from wonbank_member_link
			where member_id = ?
			""", Long.class, memberId);

		Long savedMemberLinkId = jdbc.queryForObject("""
			select member_link_id
			from wonbank_account_link
			where member_id = ? and purpose = ?
			""", Long.class, memberId, PREMIUM);

		assertThat(savedMemberLinkId).isEqualTo(localMemberLinkId);
	}

	@Test
	@DisplayName("같은 계좌를 두 용도로 연결하고 용도별 설정을 조회한다")
	void connectsBothPurposes() throws Exception {
		stubSuccess();

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());
		connect(PAYOUT, PAYOUT_GRANT).andExpect(status().isOk());

		assertThat(settingCount(memberId)).isEqualTo(2);

		clearInvocations(http);

		mvc.perform(get(API).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].purpose").value(PAYOUT))
			.andExpect(jsonPath("$[1].purpose").value(PREMIUM));

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("동일 설정을 재등록해도 한 행과 최초 연결 시각을 유지한다")
	void reconnectsSameSetting() throws Exception {
		stubSuccess();

		JsonNode first = read(connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk()).andReturn());

		JsonNode second = read(connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk()).andReturn());

		assertThat(settingCount(memberId)).isEqualTo(1);
		assertThat(second.get("linkedAt")).isEqualTo(first.get("linkedAt"));
		verify(http, times(2)).post(eq(REMOTE_API), anyString());
	}

	@Test
	@DisplayName("다른 회원은 본인의 설정만 조회하고 해제한다")
	void isolatesMembers() throws Exception {
		stubSuccess();
		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());

		clearInvocations(http);

		mvc.perform(get(API).session(otherSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$").isEmpty());

		mvc.perform(delete(API + "/" + PREMIUM).session(otherSession).with(csrf())).andExpect(status().isNoContent());

		assertThat(settingCount(otherMemberId)).isZero();
		assertThat(activeCount(memberId)).isEqualTo(1);
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("한 용도를 해제해도 다른 용도와 원뱅킹 동의는 변경하지 않는다")
	void revokesOnlyRequestedPurpose() throws Exception {
		stubSuccess();
		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());
		connect(PAYOUT, PAYOUT_GRANT).andExpect(status().isOk());

		long beforeVersion = version(PREMIUM);

		clearInvocations(http);

		revoke(PREMIUM).andExpect(status().isNoContent());

		LocalDateTime firstRevokedAt = unlinkedAt(PREMIUM);

		assertThat(firstRevokedAt).isNotNull();
		assertThat(version(PREMIUM)).isGreaterThan(beforeVersion);
		assertThat(settingCount(memberId)).isEqualTo(2);
		assertThat(activeCount(memberId)).isEqualTo(1);

		revoke(PREMIUM).andExpect(status().isNoContent());

		assertThat(unlinkedAt(PREMIUM)).isEqualTo(firstRevokedAt);

		mvc.perform(get(API).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].purpose").value(PAYOUT));

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("해제 후 재등록하면 같은 행을 다시 활성화한다")
	void reconnectsRevokedSetting() throws Exception {
		stubSuccess();
		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());
		revoke(PREMIUM).andExpect(status().isNoContent());

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());

		assertThat(settingCount(memberId)).isEqualTo(1);
		assertThat(activeCount(memberId)).isEqualTo(1);
		assertThat(unlinkedAt(PREMIUM)).isNull();
	}

	@Test
	@DisplayName("원격 검증을 거절하면 계좌 설정을 저장하지 않는다")
	void rejectsUnauthorizedGrant() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenReturn(new WonbankHttpResponse(403, """
			{
			  "code": "ACCOUNT_GRANT_NOT_AUTHORIZED",
			  "message": "사용할 수 없는 동의"
			}
			"""));

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED"));

		assertThat(settingCount(memberId)).isZero();
	}

	@Test
	@DisplayName("원격 검증 시간 초과 시 설정을 저장하지 않는다")
	void rejectsTimeout() throws Exception {
		when(http.post(eq(REMOTE_API), anyString())).thenThrow(new WonbankCommunicationException(Reason.TIMEOUT));

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isGatewayTimeout())
			.andExpect(jsonPath("$.code").value("WONBANK_TIMEOUT"));

		assertThat(settingCount(memberId)).isZero();
		verify(http, times(1)).post(eq(REMOTE_API), anyString());
	}

	@Test
	@DisplayName("원격 호출 중 해제가 커밋되면 이전 등록 요청이 복구하지 못한다")
	void rejectsRegistrationAfterConcurrentRevocation() throws Exception {
		stubSuccess();
		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isOk());

		long beforeVersion = version(PREMIUM);

		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			// 별도 변경이 커밋된 상황을 JDBC 자동 커밋으로 재현한다.
			jdbc.update("""
				update wonbank_account_link
				set unlinked_at = UTC_TIMESTAMP(6),
				    version = version + 1
				where member_id = ? and purpose = ?
				""", memberId, PREMIUM);

			return success(invocation.getArgument(1));
		}).when(http).post(eq(REMOTE_API), anyString());

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("WONBANK_ACCOUNT_SETTING_CHANGED"));

		assertThat(activeCount(memberId)).isZero();
		assertThat(version(PREMIUM)).isEqualTo(beforeVersion + 1);
	}

	@Test
	@DisplayName("원격 호출 중 근로자 권한이 해제되면 저장하지 않는다")
	void rejectsRoleChangedDuringRemoteCall() throws Exception {
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			jdbc.update("update member set role = 'ADMIN' where id = ?", memberId);

			return success(invocation.getArgument(1));
		}).when(http).post(eq(REMOTE_API), anyString());

		connect(PREMIUM, PREMIUM_GRANT).andExpect(status().isForbidden());

		assertThat(settingCount(memberId)).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{", """
		{
		  "accountRef": "invalid",
		  "grantRef": "33333333-3333-4333-8333-333333333333"
		}
		"""})
	@DisplayName("잘못된 본문은 원격 호출 없이 400으로 거절한다")
	void rejectsInvalidBody(String body) throws Exception {
		mvc.perform(put(API + "/" + PREMIUM).session(memberSession)
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_ACCOUNT_LINK_REQUEST"));

		assertThat(settingCount(memberId)).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("지원하지 않는 용도는 400으로 거절한다")
	void rejectsUnsupportedPurpose() throws Exception {
		mvc.perform(put(API + "/ACCOUNT_VERIFY").session(memberSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(PREMIUM_GRANT))).andExpect(status().isBadRequest());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("관리자는 근로자 계좌 설정 API를 사용할 수 없다")
	void rejectsAdmin() throws Exception {
		mvc.perform(get(API).session(adminSession)).andExpect(status().isForbidden());

		mvc.perform(put(API + "/" + PREMIUM).session(adminSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(PREMIUM_GRANT))).andExpect(status().isForbidden());

		mvc.perform(delete(API + "/" + PREMIUM).session(adminSession).with(csrf())).andExpect(status().isForbidden());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("비로그인 요청은 유효한 CSRF가 있어도 401로 거절한다")
	void rejectsAnonymous() throws Exception {
		mvc.perform(get(API)).andExpect(status().isUnauthorized());

		mvc.perform(
				put(API + "/" + PREMIUM).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body(PREMIUM_GRANT)))
			.andExpect(status().isUnauthorized());

		mvc.perform(delete(API + "/" + PREMIUM).with(csrf())).andExpect(status().isUnauthorized());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("로그인 상태라도 변경 요청에 CSRF가 없으면 403으로 거절한다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(put(API + "/" + PREMIUM).session(memberSession)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(PREMIUM_GRANT))).andExpect(status().isForbidden());

		mvc.perform(delete(API + "/" + PREMIUM).session(memberSession)).andExpect(status().isForbidden());

		verifyNoInteractions(http);
	}

	private void stubSuccess() {
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			return success(invocation.getArgument(1));
		}).when(http).post(eq(REMOTE_API), anyString());
	}

	private WonbankHttpResponse success(String payload) throws Exception {
		JsonNode request = objectMapper.readTree(payload);

		assertThat(request.get("externalMemberId").asString()).isEqualTo(Long.toString(memberId));

		Map<String, Object> response = new LinkedHashMap<>();
		response.put("linkId", memberId);
		response.put("externalMemberId", Long.toString(memberId));
		response.put("customerRef", CUSTOMER_REF);
		response.put("accountRef", request.get("accountRef").asString());
		response.put("grantRef", request.get("grantRef").asString());
		response.put("scope", request.get("scope").asString());
		response.put("consentVersion", "v1");
		response.put("expiresAt", null);
		response.put("checkedAt",
			nowUtc().minusSeconds(1).atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)).toString());

		return new WonbankHttpResponse(200, objectMapper.writeValueAsString(response));
	}

	private ResultActions connect(String purpose, String grantRef) throws Exception {
		return mvc.perform(put(API + "/" + purpose).session(memberSession)
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body(grantRef)));
	}

	private ResultActions revoke(String purpose) throws Exception {
		return mvc.perform(delete(API + "/" + purpose).session(memberSession).with(csrf()));
	}

	private String body(String grantRef) {
		return """
			{
			  "accountRef": "%s",
			  "grantRef": "%s"
			}
			""".formatted(ACCOUNT_REF, grantRef);
	}

	private long settingCount(long ownerId) {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_account_link
			where member_id = ?
			""", Long.class, ownerId));
	}

	private long activeCount(long ownerId) {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_account_link
			where member_id = ? and unlinked_at is null
			""", Long.class, ownerId));
	}

	private long version(String purpose) {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select version
			from wonbank_account_link
			where member_id = ? and purpose = ?
			""", Long.class, memberId, purpose));
	}

	private LocalDateTime unlinkedAt(String purpose) {
		return jdbc.queryForObject("""
			select unlinked_at
			from wonbank_account_link
			where member_id = ? and purpose = ?
			""", LocalDateTime.class, memberId, purpose);
	}

	private JsonNode read(MvcResult result) throws Exception {
		return objectMapper.readTree(result.getResponse().getContentAsString());
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private long createMember(String loginId, String role) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement("""
				insert into member (
				    login_id, password_hash, name,
				    role, nationality_type
				)
				values (?, ?, 'Account Test Member', ?, 'DOMESTIC')
				""", Statement.RETURN_GENERATED_KEYS);

			statement.setString(1, loginId);
			statement.setString(2, PASSWORD_HASH);
			statement.setString(3, role);

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}

	private MockHttpSession login(String loginId) throws Exception {
		MvcResult result = mvc.perform(post("/api/auth/login").with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		return Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));
	}
}