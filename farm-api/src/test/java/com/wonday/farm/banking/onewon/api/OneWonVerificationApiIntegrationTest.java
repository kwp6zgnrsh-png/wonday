package com.wonday.farm.banking.onewon.api;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.repository.WonbankAccountLinkRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.springframework.jdbc.core.JdbcTemplate;

import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.repository.WonbankOneWonVerificationRepository;

import tools.jackson.databind.JsonNode;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.service.WonbankOneWonConfirmService;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartService;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.MySqlTestDatabase;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = "farm.wonbank.enabled=false")
@AutoConfigureMockMvc
@Import(MySqlTestDatabase.class)
@DisplayName("농업 원뱅킹 1원 인증 API 보안 통합 테스트")
class OneWonVerificationApiIntegrationTest {

	private static final String URL = "/api/me/banking/one-won-verifications";

	private static final String REQUEST_REF = "11111111-1111-4111-8111-111111111111";

	private static final String CONFIRMATION_REF = "22222222-2222-4222-8222-222222222222";

	private static final String VERIFICATION_REF = "33333333-3333-4333-8333-333333333333";

	private static final String ACCOUNT_REF = "44444444-4444-4444-8444-444444444444";

	private static final String PASSWORD = "FarmTestPassword123!";

	private static final String CURRENT_URL = "/api/me/banking/one-won-verifications/current";

	private static final String LINK_URL = "/api/me/banking/member-link";

	private static final LocalDateTime QUERY_NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	@Autowired
	private WonbankOneWonVerificationRepository verifications;

	@Autowired
	private WonbankAccountLinkRepository accountLinks;

	@Autowired
	private WonbankMemberLinkRepository memberLinks;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MockMvc mvc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private MemberRepository members;

	@Autowired
	private PasswordEncoder encoder;

	@MockitoBean
	private WonbankOneWonStartService starts;

	@MockitoBean
	private WonbankOneWonConfirmService confirmations;

	@MockitoBean(name = "farmWonbankClock")
	private Clock clock;

	@BeforeEach
	void fixedVerificationClock() {
		when(clock.instant()).thenReturn(QUERY_NOW.toInstant(ZoneOffset.UTC));
	}

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		for (Long memberId : createdMemberIds) {
			jdbc.update("""
				delete from wonbank_account_link
				where member_id = ?
				""", memberId);

			jdbc.update("""
				delete from wonbank_one_won_verification
				where member_id = ?
				""", memberId);

			jdbc.update("""
				delete from wonbank_member_link
				where member_id = ?
				""", memberId);

			members.deleteById(memberId);
		}
	}

	@Test
	@DisplayName("인증과 연결이 없으면 200과 미등록 상태를 반환한다")
	void returnsUnregisteredState() throws Exception {
		Account account = login(MemberRole.WORKER);

		mvc.perform(get(CURRENT_URL).session(account.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.exists").value(false));

		mvc.perform(get(LINK_URL).session(account.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.linked").value(false));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("진행 중 인증은 본인에게만 보이고 내부 요청 정보는 노출하지 않는다")
	void isolatesPendingVerification(MemberRole role) throws Exception {
		Account owner = login(role);

		Account other = login(role == MemberRole.WORKER ? MemberRole.EMPLOYER : MemberRole.WORKER);

		WonbankOneWonVerification verification = seedVerification(owner.memberId(), false);

		MvcResult result = mvc.perform(get(CURRENT_URL).session(owner.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.exists").value(true))
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.requestRef").value(verification.getRequestRef()))
			.andExpect(jsonPath("$.verificationRef").value(verification.getVerificationRef()))
			.andReturn();

		JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());

		// 필드 허용 목록으로 요청 키·HMAC·암호문 등의 노출을 차단한다.
		assertThat(body.propertyNames()).containsExactlyInAnyOrder("exists", "requestRef", "status", "verificationRef",
			"requestedAt", "expiresAt");

		OffsetDateTime requestedAt = OffsetDateTime.parse(body.get("requestedAt").asString());

		assertThat(requestedAt.toInstant()).isEqualTo(QUERY_NOW.toInstant(ZoneOffset.UTC));

		assertThat(requestedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		mvc.perform(get(CURRENT_URL).session(other.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.exists").value(false));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("완료된 연결은 본인에게만 보이고 완료 인증은 진행 목록에서 제외한다")
	void isolatesCompletedMemberLink(MemberRole role) throws Exception {
		Account owner = login(role);

		Account other = login(role == MemberRole.WORKER ? MemberRole.EMPLOYER : MemberRole.WORKER);

		WonbankOneWonVerification verification = seedVerification(owner.memberId(), true);

		MvcResult result = mvc.perform(get(LINK_URL).session(owner.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.linked").value(true))
			.andExpect(jsonPath("$.linkId").value(owner.memberId()))
			.andExpect(jsonPath("$.verifiedAccountRef").value(verification.getVerifiedAccountRef()))
			.andReturn();

		JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());

		assertThat(body.propertyNames()).containsExactlyInAnyOrder("linked", "linkId", "verifiedAccountRef", "linkedAt",
			"lastVerifiedAt");

		OffsetDateTime linkedAt = OffsetDateTime.parse(body.get("linkedAt").asString());

		assertThat(linkedAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		mvc.perform(get(LINK_URL).session(other.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.linked").value(false));

		mvc.perform(get(CURRENT_URL).session(owner.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.exists").value(false));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/me/banking/one-won-verifications/current", "/api/me/banking/member-link",
		"/api/me/banking/salary-account"})
	@DisplayName("연결 조회는 비로그인 요청을 401로 거절한다")
	void rejectsAnonymousQuery(String url) throws Exception {
		mvc.perform(get(url)).andExpect(status().isUnauthorized());

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/me/banking/one-won-verifications/current", "/api/me/banking/member-link",
		"/api/me/banking/salary-account"})
	@DisplayName("연결 조회는 허용되지 않은 역할을 403으로 거절한다")
	void rejectsUnsupportedQueryRole(String url) throws Exception {
		mvc.perform(get(url).with(user("unsupported-user").roles("OTHER"))).andExpect(status().isForbidden());

		verifyNoInteractions(starts, confirmations);
	}

	private WonbankOneWonVerification seedVerification(long memberId, boolean complete) {
		String requestRef = UUID.randomUUID().toString();
		String verificationRef = UUID.randomUUID().toString();

		WonbankOneWonVerification verification = WonbankOneWonVerification.create(memberId, requestRef,
			"one-won-start:" + requestRef, "a".repeat(64), QUERY_NOW);

		// 조회 테스트 전용 합성 암호문이며 복호화 용도가 아니다.
		verification.attachStartRequestSnapshot("v1:dGVzdA");

		verification.recordStarted(
			new WonbankOneWonStartResponse(verificationRef, "PENDING", QUERY_NOW.atOffset(ZoneOffset.UTC),
				QUERY_NOW.plusMinutes(10).atOffset(ZoneOffset.UTC)), QUERY_NOW);

		if (complete) {
			WonbankOneWonConfirmResponse response = new WonbankOneWonConfirmResponse(verificationRef, "VERIFIED",
				memberId, UUID.randomUUID().toString(), QUERY_NOW.plusSeconds(30).atOffset(ZoneOffset.UTC));

			verification.recordVerified(response, QUERY_NOW.plusSeconds(30));

			memberLinks.saveAndFlush(WonbankMemberLink.create(memberId, response));
		}

		return verifications.saveAndFlush(verification);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("급여 계좌 동의는 본인에게만 보이고 허용한 필드만 반환한다")
	void isolatesSalaryAccountSetting(MemberRole role) throws Exception {
		Account owner = login(role);

		Account other = login(role == MemberRole.WORKER ? MemberRole.EMPLOYER : MemberRole.WORKER);

		WonbankOneWonVerification verification = seedVerification(owner.memberId(), true);

		long memberLinkId = memberLinks.findByMemberId(owner.memberId()).orElseThrow().getId().longValue();

		String grantRef = UUID.randomUUID().toString();

		accountLinks.saveAndFlush(WonbankAccountLink.create(owner.memberId(), memberLinkId, Purpose.forRole(role),
			verification.getVerifiedAccountRef(), grantRef, "v1", null, QUERY_NOW.plusMinutes(1),
			QUERY_NOW.plusMinutes(1)));

		// 실제 등록 완료 후의 회원 버전을 조회용 데이터에 반영한다.
		jdbc.update("""
			update member
			set salary_account_version = 1
			where id = ?
			""", owner.memberId());

		MvcResult result = mvc.perform(get("/api/me/banking/salary-account").session(owner.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.configured").value(true))
			.andExpect(jsonPath("$.expired").value(false))
			.andExpect(jsonPath("$.purpose").value(Purpose.forRole(role).name()))
			.andExpect(jsonPath("$.version").value(1))
			.andExpect(jsonPath("$.accountRef").value(verification.getVerifiedAccountRef()))
			.andExpect(jsonPath("$.grantRef").value(grantRef))
			.andReturn();

		JsonNode body = objectMapper.readTree(result.getResponse().getContentAsByteArray());

		assertThat(body.propertyNames()).containsExactlyInAnyOrder("configured", "expired", "purpose", "version",
			"accountRef", "grantRef", "consentVersion", "expiresAt", "verifiedAt");

		mvc.perform(get("/api/me/banking/salary-account").session(other.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.configured").value(false))
			.andExpect(jsonPath("$.version").value(0));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("고용주와 근로자는 로그인 세션과 CSRF로 인증을 시작하고 확인한다")
	void allowsBothRoles(MemberRole role) throws Exception {
		Account account = login(role);

		when(starts.start(account.memberId(), REQUEST_REF, "020", "1002123456789")).thenReturn(startResponse());

		mvc.perform(post(URL).session(account.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.content(startBody()))
			.andExpect(status().isCreated())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.verificationRef").value(VERIFICATION_REF))
			.andExpect(jsonPath("$.status").value("PENDING"));

		when(confirmations.confirm(account.memberId(), REQUEST_REF, CONFIRMATION_REF, "001234")).thenReturn(
			confirmResponse());

		mvc.perform(post(confirmUrl()).session(account.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.content(confirmBody("\"001234\"")))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.status").value("VERIFIED"))
			.andExpect(jsonPath("$.linkId").value(7))
			.andExpect(jsonPath("$.accountRef").value(ACCOUNT_REF));

		verify(starts).start(account.memberId(), REQUEST_REF, "020", "1002123456789");

		verify(confirmations).confirm(account.memberId(), REQUEST_REF, CONFIRMATION_REF, "001234");
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("비로그인 요청은 유효한 CSRF가 있어도 401로 거절한다")
	void rejectsAnonymous(boolean confirm) throws Exception {
		mvc.perform(request(confirm).with(csrf())).andExpect(status().isUnauthorized());

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("로그인했어도 CSRF가 없으면 서비스 호출 전에 거절한다")
	void rejectsMissingCsrf(boolean confirm) throws Exception {
		Account account = login(MemberRole.WORKER);

		mvc.perform(request(confirm).session(account.session())).andExpect(status().isForbidden());

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("로그인 세션의 CSRF가 잘못되면 서비스 호출 전에 거절한다")
	void rejectsInvalidCsrf(boolean confirm) throws Exception {
		Account account = login(MemberRole.EMPLOYER);

		mvc.perform(request(confirm).session(account.session()).with(csrf().useInvalidToken()))
			.andExpect(status().isForbidden());

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("농업 고용주·근로자 역할이 아닌 인증 사용자는 거절한다")
	void rejectsUnsupportedRole(boolean confirm) throws Exception {
		mvc.perform(request(confirm).with(user("unsupported-user").roles("OTHER")).with(csrf()))
			.andExpect(status().isForbidden());

		verifyNoInteractions(starts, confirmations);
	}

	@Test
	@DisplayName("숫자로 보낸 계좌번호는 자동 문자열 변환 없이 400으로 거절한다")
	void rejectsNumericAccountNumber() throws Exception {
		Account account = login(MemberRole.WORKER);

		String body = """
			{
			  "requestRef": "%s",
			  "bankCode": "020",
			  "accountNumber": 1002123456789
			}
			""".formatted(REQUEST_REF);

		mvc.perform(
				post(URL).session(account.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest
	@ValueSource(strings = {"123456", "\"123\"", "null"})
	@DisplayName("인증번호가 숫자이거나 6자리 문자열이 아니면 400으로 거절한다")
	void rejectsInvalidCodeType(String codeToken) throws Exception {
		Account account = login(MemberRole.WORKER);

		mvc.perform(post(confirmUrl()).session(account.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(confirmBody(codeToken)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("지원하지 않는 Accept 형식은 인증 실행 전에 406으로 거절한다")
	void rejectsUnsupportedAccept(boolean confirm) throws Exception {
		Account account = login(MemberRole.WORKER);

		mvc.perform(request(confirm).session(account.session()).with(csrf()).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable());

		verifyNoInteractions(starts, confirmations);
	}

	@ParameterizedTest(name = "인증 확인 요청={0}")
	@ValueSource(booleans = {false, true})
	@DisplayName("지원하지 않는 Content-Type은 인증 실행 전에 415로 거절한다")
	void rejectsUnsupportedContentType(boolean confirm) throws Exception {
		Account account = login(MemberRole.WORKER);

		mvc.perform(request(confirm).session(account.session()).with(csrf()).contentType(MediaType.TEXT_PLAIN))
			.andExpect(status().isUnsupportedMediaType());

		verifyNoInteractions(starts, confirmations);
	}

	@Test
	@DisplayName("인증번호 불일치는 농업 오류 코드와 남은 횟수로 반환한다")
	void returnsCodeMismatch() throws Exception {
		Account account = login(MemberRole.WORKER);

		when(confirmations.confirm(account.memberId(), REQUEST_REF, CONFIRMATION_REF, "001234")).thenThrow(
			new WonbankOneWonException(WonbankOneWonException.Reason.INVALID_CODE, 3));

		mvc.perform(post(confirmUrl()).session(account.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(confirmBody("\"001234\"")))
			.andExpect(status().isBadRequest())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.code").value("ONE_WON_INVALID_CODE"))
			.andExpect(jsonPath("$.remainingAttempts").value(3));
	}

	@Test
	@DisplayName("원뱅킹 시간 초과는 실패 확정이 아닌 재시도 가능한 504로 반환한다")
	void returnsTimeout() throws Exception {
		Account account = login(MemberRole.EMPLOYER);

		when(starts.start(anyLong(), anyString(), anyString(), anyString())).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		mvc.perform(post(URL).session(account.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(startBody()))
			.andExpect(status().isGatewayTimeout())
			.andExpect(header().string("Cache-Control", containsString("no-store")))
			.andExpect(jsonPath("$.code").value("WONBANK_TIMEOUT"));
	}

	private Account login(MemberRole role) throws Exception {
		Member member = members.saveAndFlush(
			new Member("one-won-api-" + UUID.randomUUID(), encoder.encode(PASSWORD), "API 테스트 회원", "01012345678",
				role));

		long memberId = member.getId().longValue();
		createdMemberIds.add(memberId);

		String credentials = objectMapper.writeValueAsString(
			Map.of("loginId", member.getLoginId(), "password", PASSWORD));

		MvcResult result = mvc.perform(
				post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(credentials))
			.andExpect(status().isNoContent())
			.andReturn();

		MockHttpSession session = (MockHttpSession)result.getRequest().getSession(false);

		if (session == null) {
			throw new IllegalStateException("로그인 세션이 생성되지 않았습니다.");
		}

		return new Account(memberId, session);
	}

	private MockHttpServletRequestBuilder request(boolean confirm) {
		return post(confirm ? confirmUrl() : URL).contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(confirm ? confirmBody("\"001234\"") : startBody());
	}

	private String startBody() {
		return """
			{
			  "requestRef": "%s",
			  "bankCode": "020",
			  "accountNumber": "1002123456789"
			}
			""".formatted(REQUEST_REF);
	}

	private String confirmBody(String codeToken) {
		return """
			{
			  "confirmationRef": "%s",
			  "code": %s
			}
			""".formatted(CONFIRMATION_REF, codeToken);
	}

	private String confirmUrl() {
		return URL + "/" + REQUEST_REF + "/confirm";
	}

	private WonbankOneWonStartResponse startResponse() {
		return new WonbankOneWonStartResponse(VERIFICATION_REF, "PENDING",
			OffsetDateTime.parse("2026-12-07T12:00:00+09:00"), OffsetDateTime.parse("2026-12-07T12:10:00+09:00"));
	}

	private WonbankOneWonConfirmResponse confirmResponse() {
		return new WonbankOneWonConfirmResponse(VERIFICATION_REF, "VERIFIED", 7L, ACCOUNT_REF,
			OffsetDateTime.parse("2026-12-07T12:01:00+09:00"));
	}

	private record Account(long memberId, MockHttpSession session) {
	}
}
