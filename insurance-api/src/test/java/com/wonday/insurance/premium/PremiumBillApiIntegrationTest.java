package com.wonday.insurance.premium;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@DisplayName("보험료 청구 생성·조회 API MySQL 통합 테스트")
class PremiumBillApiIntegrationTest {

	private static final String API = "/api/contracts/{contractId}/premium-bills";

	private static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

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

	private static final LocalDateTime ACCEPTED_AT_UTC = LocalDateTime.parse("2026-01-31T10:00:00")
		.atOffset(ZoneOffset.ofHours(9))
		.withOffsetSameInstant(ZoneOffset.UTC)
		.toLocalDateTime();

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper objectMapper;

	private long contractId;

	private MockHttpSession memberSession;
	private MockHttpSession otherSession;
	private MockHttpSession adminSession;

	@BeforeEach
	void setUp() throws Exception {
		String suffix = UUID.randomUUID().toString();

		String memberLogin = "bill-worker-" + suffix;
		long memberId = createMember(memberLogin, "WORKER");
		memberSession = login(memberLogin);

		String otherLogin = "bill-other-" + suffix;
		createMember(otherLogin, "WORKER");
		otherSession = login(otherLogin);

		String adminLogin = "bill-admin-" + suffix;
		createMember(adminLogin, "ADMIN");
		adminSession = login(adminLogin);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Bill API Product', 'Synthetic fixture', 'ACTIVE')
			""", "BILL-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json,
			    station_selection_rule, window_rule,
			    index_rules_json, payout_rules_json
			)
			values (
			    ?, 1, '2026-01-01',
			    'Synthetic terms', ?,
			    '[]', '{}', '{"coveragePeriod":"P1Y"}',
			    '{}', '{}'
			)
			""", productId, TERMS);

		contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (?, ?, true, ?, ?, ?, 'ACTIVE')
			""", memberId, versionId, ACCEPTED_AT_UTC, ACCEPTED_AT_UTC, ACCEPTED_AT_UTC.plusYears(1));
	}

	@Test
	@DisplayName("미생성 계약의 조회는 빈 배열을 반환하고 청구를 만들지 않는다")
	void getDoesNotCreateBills() throws Exception {
		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$").isEmpty());

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("본인 계약에 12회 청구를 생성하고 GMT+9 예정일을 반환한다")
	void createsBills() throws Exception {
		mvc.perform(post(API, contractId).session(memberSession).with(csrf()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$.length()").value(12))
			.andExpect(jsonPath("$[0].billId").isNumber())
			.andExpect(jsonPath("$[0].contractId").value(contractId))
			.andExpect(jsonPath("$[0].installmentNumber").value(1))
			.andExpect(jsonPath("$[0].amount").value(11600))
			.andExpect(jsonPath("$[0].currency").value("KRW"))
			.andExpect(jsonPath("$[0].status").value("READY"))
			.andExpect(jsonPath("$[0].dueAt").value("2026-01-31T10:00:00+09:00"))
			.andExpect(jsonPath("$[1].dueAt").value("2026-02-28T10:00:00+09:00"))
			.andExpect(jsonPath("$[2].dueAt").value("2026-03-31T10:00:00+09:00"))
			.andExpect(jsonPath("$[11].installmentNumber").value(12))
			.andExpect(jsonPath("$[11].amount").value(11400));

		assertThat(count()).isEqualTo(12);

		assertThat(jdbc.queryForObject("""
			select sum(amount)
			from premium_bill
			where contract_id = ?
			""", Long.class, contractId)).isEqualTo(139_000L);
	}

	@Test
	@DisplayName("생성 재요청은 동일한 청구를 반환하고 중복 생성하지 않는다")
	void repeatedPostReturnsExistingBills() throws Exception {
		MvcResult first = mvc.perform(post(API, contractId).session(memberSession).with(csrf()))
			.andExpect(status().isOk())
			.andReturn();

		MvcResult second = mvc.perform(post(API, contractId).session(memberSession).with(csrf()))
			.andExpect(status().isOk())
			.andReturn();

		assertThat(objectMapper.readTree(second.getResponse().getContentAsString())).isEqualTo(
			objectMapper.readTree(first.getResponse().getContentAsString()));

		assertThat(count()).isEqualTo(12);
	}

	@Test
	@DisplayName("조회 응답에 동의·계좌·선점 토큰 등 내부 실행 정보를 노출하지 않는다")
	void hidesInternalExecutionFields() throws Exception {
		mvc.perform(post(API, contractId).session(memberSession).with(csrf())).andExpect(status().isOk());

		mvc.perform(get(API, contractId).session(memberSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(12))
			.andExpect(jsonPath("$[0].grantRef").doesNotExist())
			.andExpect(jsonPath("$[0].sourceAccountRef").doesNotExist())
			.andExpect(jsonPath("$[0].externalMemberId").doesNotExist())
			.andExpect(jsonPath("$[0].leaseToken").doesNotExist())
			.andExpect(jsonPath("$[0].leaseUntil").doesNotExist());
	}

	@Test
	@DisplayName("다른 회원은 해당 계약의 청구를 생성하거나 조회하지 못한다")
	void rejectsOtherMembersContract() throws Exception {
		mvc.perform(get(API, contractId).session(otherSession))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));

		mvc.perform(post(API, contractId).session(otherSession).with(csrf()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "01", "12 3", "0x2a", "+42", "9223372036854775808"})
	@DisplayName("잘못된 원본 계약 ID는 다른 숫자로 변환하지 않고 400으로 거절한다")
	void rejectsMalformedContractId(String invalidId) throws Exception {
		mvc.perform(get(API, invalidId).session(memberSession))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CONTRACT_ID"));

		mvc.perform(post(API, invalidId).session(memberSession).with(csrf()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CONTRACT_ID"));

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("관리자는 근로자 청구 생성·조회 API를 사용할 수 없다")
	void rejectsAdmin() throws Exception {
		mvc.perform(get(API, contractId).session(adminSession)).andExpect(status().isForbidden());

		mvc.perform(post(API, contractId).session(adminSession).with(csrf())).andExpect(status().isForbidden());

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("비로그인 요청은 유효한 CSRF가 있어도 401로 거절한다")
	void rejectsAnonymous() throws Exception {
		mvc.perform(get(API, contractId)).andExpect(status().isUnauthorized());

		mvc.perform(post(API, contractId).with(csrf())).andExpect(status().isUnauthorized());

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("로그인 상태라도 생성 요청의 CSRF가 누락되면 거절한다")
	void rejectsMissingCsrf() throws Exception {
		mvc.perform(post(API, contractId).session(memberSession)).andExpect(status().isForbidden());

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("지원하지 않는 Accept 헤더는 406으로 응답한다")
	void rejectsUnsupportedAccept() throws Exception {
		mvc.perform(get(API, contractId).session(memberSession).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable())
			.andExpect(header().string("Cache-Control", "no-store"));

		assertThat(count()).isZero();
	}

	private long count() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from premium_bill
			where contract_id = ?
			""", Long.class, contractId));
	}

	private long createMember(String loginId, String role) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Bill API Member', ?, 'DOMESTIC')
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