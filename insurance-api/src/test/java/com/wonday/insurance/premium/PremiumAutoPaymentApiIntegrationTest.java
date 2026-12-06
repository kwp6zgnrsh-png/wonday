package com.wonday.insurance.premium;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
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
import java.util.List;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.wonday.insurance.banking.WonbankHttpClient;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@DisplayName("보험료 자동 납부 설정 API MySQL 통합 테스트")
class PremiumAutoPaymentApiIntegrationTest {

	private static final String API = "/api/contracts/{contractId}/auto-payment";

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TERMS = """
		{
		  "amount": 139000,
		  "currency": "KRW",
		  "billingPeriod": "ANNUAL",
		  "coveragePeriod": "P1Y",
		  "status": "PROJECT_CONFIRMED",
		  "installments": {
		    "count": 12,
		    "regularCount": 11,
		    "regularAmount": 11600,
		    "finalAmount": 11400,
		    "interval": "P1M"
		  }
		}
		""";

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private PremiumBillCreationService creation;

	@Autowired
	private Clock clock;

	@MockitoBean
	private WonbankHttpClient http;

	private long memberId;
	private long contractId;

	private MockHttpSession memberSession;
	private MockHttpSession otherSession;
	private MockHttpSession adminSession;

	@BeforeEach
	void setUp() throws Exception {
		String suffix = UUID.randomUUID().toString();

		String workerLogin = "auto-worker-" + suffix;
		memberId = createMember(workerLogin, "WORKER");
		memberSession = login(workerLogin);

		String otherLogin = "auto-other-" + suffix;
		createMember(otherLogin, "WORKER");
		otherSession = login(otherLogin);

		String adminLogin = "auto-admin-" + suffix;
		createMember(adminLogin, "ADMIN");
		adminSession = login(adminLogin);

		LocalDateTime accepted = nowUtc().minusDays(1);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Auto Payment Product', 'Synthetic fixture', 'ACTIVE')
			""", "AUTO-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (?, 1, ?, 'Synthetic terms', ?,
			        '[]', '{}', '{"coveragePeriod":"P1Y"}', '{}', '{}')
			""", productId, accepted, TERMS);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, accepted, accepted, accepted.plusYears(1));

		creation.createIfAbsent(memberId, contractId);

		long memberLinkId = insert("""
			insert into wonbank_member_link (
			    member_id, wonbank_link_id, wonbank_customer_ref,
			    linked_at, last_verified_at
			)
			values (?, ?, '11111111-1111-4111-8111-111111111111', ?, ?)
			""", memberId, memberId, accepted, accepted);

		insert("""
			insert into wonbank_account_link (
			    member_id, member_link_id, purpose,
			    account_ref, grant_ref, consent_version,
			    linked_at, verified_at
			)
			values (?, ?, 'PREMIUM_PAYMENT', ?, ?, 'v1', ?, ?)
			""", memberId, memberLinkId, ACCOUNT_REF, GRANT_REF, accepted, accepted);
	}

	@Test
	@DisplayName("설정이 없으면 미신청 상태를 반환하고 행을 생성하지 않는다")
	void returnsDisabledWithoutCreatingRow() throws Exception {
		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.contractId").value(contractId))
			.andExpect(jsonPath("$.enabled").value(false))
			.andExpect(jsonPath("$.enabledAt").value(org.hamcrest.Matchers.nullValue()))
			.andExpect(jsonPath("$.disabledAt").value(org.hamcrest.Matchers.nullValue()));

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("자동 납부 신청은 설정만 저장하고 청구나 원뱅킹을 실행하지 않는다")
	void enablesWithoutCharging() throws Exception {
		MvcResult result = enable(memberSession).andExpect(status().isOk())
			.andExpect(jsonPath("$.enabled").value(true))
			.andExpect(header().string("Cache-Control", "no-store"))
			.andReturn();

		assertThat(settingCount()).isEqualTo(1);

		JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());

		OffsetDateTime enabledAt = OffsetDateTime.parse(response.get("enabledAt").asString());

		assertThat(enabledAt.getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		LocalDateTime stored = jdbc.queryForObject("""
			select enabled_at
			from premium_auto_payment
			where contract_id = ?
			""", LocalDateTime.class, contractId);

		assertThat(enabledAt.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()).isEqualTo(stored);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from premium_bill
			where contract_id = ? and status = 'READY'
			""", Long.class, contractId)).isEqualTo(12L);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from premium_bill
			where contract_id = ? and requested_at is not null
			""", Long.class, contractId)).isZero();

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("동일 신청을 반복해도 최초 신청 시각과 버전을 유지한다")
	void repeatedEnablePreservesSetting() throws Exception {
		enable(memberSession).andExpect(status().isOk());

		Map<String, Object> before = setting();

		enable(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));

		assertThat(setting()).isEqualTo(before);
		assertThat(settingCount()).isEqualTo(1);
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("해제와 재해제는 같은 설정 행과 최초 해제 시각을 유지한다")
	void disablesIdempotently() throws Exception {
		enable(memberSession).andExpect(status().isOk());

		disable(memberSession).andExpect(status().isNoContent());

		Map<String, Object> disabled = setting();

		disable(memberSession).andExpect(status().isNoContent());

		assertThat(setting()).isEqualTo(disabled);
		assertThat(settingCount()).isEqualTo(1);

		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.enabled").value(false))
			.andExpect(jsonPath("$.disabledAt").isNotEmpty());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("신청 전 해제 요청은 성공하고 설정 행을 만들지 않는다")
	void acceptsDisableBeforeEnable() throws Exception {
		disable(memberSession).andExpect(status().isNoContent());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("해제 후 재신청은 기존 행을 다시 활성화한다")
	void reenablesExistingSetting() throws Exception {
		enable(memberSession).andExpect(status().isOk());

		Object originalId = setting().get("id");

		disable(memberSession).andExpect(status().isNoContent());

		Object disabledAt = setting().get("disabled_at");

		enable(memberSession).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));

		assertThat(settingCount()).isEqualTo(1);
		assertThat(setting().get("id")).isEqualTo(originalId);
		assertThat(setting().get("disabled_at")).isEqualTo(disabledAt);
		verifyNoInteractions(http);
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing", "unlinked", "expired"})
	@DisplayName("출금 계좌가 사용 불가하면 신청 설정을 저장하지 않는다")
	void rejectsUnavailableAccount(String kind) throws Exception {
		switch (kind) {
			case "missing" -> jdbc.update("delete from wonbank_account_link where member_id = ?", memberId);
			case "unlinked" -> jdbc.update("""
				update wonbank_account_link
				set unlinked_at = ?
				where member_id = ?
				""", nowUtc(), memberId);
			case "expired" -> jdbc.update("""
				update wonbank_account_link
				set expires_at = ?
				where member_id = ?
				""", nowUtc().minusSeconds(1), memberId);
			default -> throw new IllegalArgumentException(kind);
		}

		enable(memberSession).andExpect(status().isConflict());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("청구 일정이 불완전하면 자동 납부를 신청하지 못한다")
	void rejectsIncompleteSchedule() throws Exception {
		jdbc.update("""
			delete from premium_bill
			where contract_id = ? and installment_number = 12
			""", contractId);

		enable(memberSession).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PREMIUM_BILL_SCHEDULE_REQUIRED"));

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("계약이 종료되고 계좌가 해제돼도 자동 납부는 해제할 수 있다")
	void allowsDisablingAfterContractTermination() throws Exception {
		enable(memberSession).andExpect(status().isOk());

		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		jdbc.update("""
			update wonbank_account_link
			set unlinked_at = ?
			where member_id = ?
			""", nowUtc(), memberId);

		disable(memberSession).andExpect(status().isNoContent());

		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.enabled").value(false));

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("종료된 계약은 새 자동 납부 신청을 거절한다")
	void rejectsEnablingTerminatedContract() throws Exception {
		jdbc.update("""
			update insurance_contract
			set status = 'TERMINATED'
			where id = ?
			""", contractId);

		enable(memberSession).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PREMIUM_AUTO_PAYMENT_NOT_ALLOWED"));

		assertThat(settingCount()).isZero();
	}

	@Test
	@DisplayName("다른 회원은 본인 계약이 아닌 설정을 조회·신청·해제할 수 없다")
	void isolatesMembers() throws Exception {
		mvc.perform(get(API, contractId).session(otherSession)).andExpect(status().isNotFound());

		enable(otherSession).andExpect(status().isNotFound());
		disable(otherSession).andExpect(status().isNotFound());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("관리자는 근로자 자동 납부 API를 사용할 수 없다")
	void rejectsAdmin() throws Exception {
		mvc.perform(get(API, contractId).session(adminSession)).andExpect(status().isForbidden());

		enable(adminSession).andExpect(status().isForbidden());
		disable(adminSession).andExpect(status().isForbidden());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("비로그인 요청은 유효한 CSRF가 있어도 거절한다")
	void rejectsAnonymous() throws Exception {
		mvc.perform(get(API, contractId)).andExpect(status().isUnauthorized());

		mvc.perform(put(API, contractId).with(csrf())).andExpect(status().isUnauthorized());

		mvc.perform(delete(API, contractId).with(csrf())).andExpect(status().isUnauthorized());

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("로그인 상태라도 변경 요청에 CSRF가 없으면 거절한다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(put(API, contractId).session(memberSession)).andExpect(status().isForbidden());

		mvc.perform(delete(API, contractId).session(memberSession)).andExpect(status().isForbidden());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "01", "-1", "1 2", "0x1", "9223372036854775808"})
	@DisplayName("잘못된 원본 계약 ID는 400으로 거절한다")
	void rejectsMalformedContractId(String invalidId) throws Exception {
		mvc.perform(get(API, invalidId).session(memberSession)).andExpect(status().isBadRequest());

		mvc.perform(put(API, invalidId).session(memberSession).with(csrf())).andExpect(status().isBadRequest());

		mvc.perform(delete(API, invalidId).session(memberSession).with(csrf())).andExpect(status().isBadRequest());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("지원하지 않는 Accept 요청은 설정을 변경하기 전에 거절한다")
	void rejectsUnsupportedAcceptBeforeEnabling() throws Exception {
		mvc.perform(put(API, contractId).session(memberSession).with(csrf()).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable());

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("동시 최초 신청도 설정 한 행만 저장한다")
	void serializesConcurrentEnable() throws Exception {
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<Integer> first = executor.submit(() -> enableConcurrently(ready, start));
			Future<Integer> second = executor.submit(() -> enableConcurrently(ready, start));

			try {
				assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))).containsExactly(
					200, 200);
			} finally {
				start.countDown();
				first.cancel(true);
				second.cancel(true);
				executor.shutdownNow();
			}
		}

		assertThat(settingCount()).isEqualTo(1);

		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.enabled").value(true));

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("저장 상태가 ACTIVE여도 보장 기간이 끝났으면 자동출금 신청을 거절한다")
	void rejectsExpiredCoverageEvenWhenStoredStatusIsActive() throws Exception {
		jdbc.update("""
			update insurance_contract
			set coverage_to = ?,
			    status = 'ACTIVE'
			where id = ?
			""", nowUtc().minusSeconds(1), contractId);

		enable(memberSession)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code")
				.value("PREMIUM_AUTO_PAYMENT_NOT_ALLOWED"));

		assertThat(settingCount()).isZero();
		verifyNoInteractions(http);
	}

	private int enableConcurrently(CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 시작을 기다리지 못했습니다.");
		}

		return enable(memberSession).andReturn().getResponse().getStatus();
	}

	private ResultActions enable(MockHttpSession session) throws Exception {
		return mvc.perform(put(API, contractId).session(session).with(csrf()).accept(MediaType.APPLICATION_JSON));
	}

	private ResultActions disable(MockHttpSession session) throws Exception {
		return mvc.perform(delete(API, contractId).session(session).with(csrf()).accept(MediaType.APPLICATION_JSON));
	}

	private long settingCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from premium_auto_payment
			where contract_id = ?
			""", Long.class, contractId));
	}

	private Map<String, Object> setting() {
		return jdbc.queryForMap("""
			select *
			from premium_auto_payment
			where contract_id = ?
			""", contractId);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private long createMember(String loginId, String role) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Auto Payment Member', ?, 'DOMESTIC')
			""", loginId, PASSWORD_HASH, role);
	}

	private MockHttpSession login(String loginId) throws Exception {
		MvcResult result = mvc.perform(post("/api/auth/login").with(csrf())
			.contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(loginId, PASSWORD))).andExpect(status().isNoContent()).andReturn();

		return Objects.requireNonNull((MockHttpSession)result.getRequest().getSession(false));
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