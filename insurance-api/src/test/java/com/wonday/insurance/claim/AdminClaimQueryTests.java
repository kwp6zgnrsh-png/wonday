package com.wonday.insurance.claim;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import com.wonday.insurance.member.IdentityCipher;
import com.wonday.insurance.member.IdentityType;

import org.junit.jupiter.api.DisplayName;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankHttpClient;
import com.wonday.insurance.banking.WonbankHttpResponse;
import com.wonday.insurance.payout.InsurancePayoutExecutionResult;
import com.wonday.insurance.payout.InsurancePayoutExecutionService;

import tools.jackson.databind.JsonNode;

import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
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

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest(properties = {"insurance.farm.base-url=http://127.0.0.1:1", "insurance.farm.polling.enabled=false"})
@AutoConfigureMockMvc
class AdminClaimQueryTests {
	private static final String ROOT = "/api/admin/claims", PASSWORD = "test-password";
	private static final Instant NOW = Instant.parse("2026-11-28T03:00:00.123456Z");
	@Autowired
	MockMvc mvc;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	ClaimRepository claims;
	@org.springframework.test.context.bean.override.mockito.MockitoSpyBean
	ClaimHistoryRepository history;
	@Autowired
	ObjectMapper json;
	@Autowired
	IdentityCipher cipher;
	@MockitoBean
	Clock clock;
	private Account admin, one, two;
	private long versionId;
	private int sequence;

	private static final String PAYOUT_PATH = "/api/internal/claim-payouts";

	private static final String PAYOUT_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String PAYOUT_GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String PAYOUT_INSURER = "33333333-3333-4333-8333-333333333333";

	@MockitoBean
	private WonbankHttpClient wonbankHttp;

	@Autowired
	private InsurancePayoutExecutionService payoutExecutions;

	@BeforeEach
	void prepare() throws Exception {
		for (String table : List.of("insurance_payout", "wonbank_account_link", "wonbank_member_link", "claim_approval",
			"claim_payout_band", "claim_history", "risk_assessment", "claim_case", "platform_work_event",
			"platform_work_cursor", "insurance_contract", "platform_link", "product_version", "insurance_product",
			"member")) {
			jdbc.update("delete from " + table);
		}
		when(clock.instant()).thenReturn(NOW);
		admin = account("관리자", true);
		one = account("근로자 A", false);
		two = account("근로자 B", false);
		sequence = 7000;
		long productId = insert(
			"insert into insurance_product (product_code,name,description,status) values ('ADMIN-CLAIM','시연 보험','시연 설명','ACTIVE')");
		versionId = insert("""
			insert into product_version (product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
			values (?,1,'2026-01-01 00:00:00','가입 당시 약관','{}','[]','{}','{}','{}','{}')
			""", productId);
	}

	@Test
	void listsDifferentMembersWithStatusAndMemberFiltersAndKeysetPagination() throws Exception {
		Fixture a = claim(one, "REVIEWING"), b = claim(two, "PAID"), c = claim(one, "REVIEWING");
		String first = mvc.perform(get(ROOT).session(admin.session()).param("limit", "2"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].id").value(c.id()))
			.andExpect(jsonPath("$.items[1].id").value(b.id()))
			.andExpect(jsonPath("$.hasMore").value(true))
			.andReturn()
			.getResponse()
			.getContentAsString();
		mvc.perform(get(ROOT).session(admin.session())
				.param("limit", "2")
				.param("beforeId", Long.toString(number(first, "$.nextBeforeId"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(a.id()))
			.andExpect(jsonPath("$.hasMore").value(false));
		mvc.perform(
				get(ROOT).session(admin.session()).param("status", "REVIEWING").param("memberId", Long.toString(one.id())))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].memberName").value("근로자 A"));
		mvc.perform(get(ROOT).session(admin.session()).param("status", "PAID"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].id").value(b.id()));
		mvc.perform(get(ROOT).session(admin.session()).param("status", "FUTURE_STATUS"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void detailReadsStoredContractAndFirstEventWithoutChangingWorkOffsets() throws Exception {
		var claim = claim(one, "REVIEWING");
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.claim.memberId").value(one.id()))
			.andExpect(jsonPath("$.claim.productVersionNo").value(1))
			.andExpect(jsonPath("$.claim.openedAt").value("2026-11-28T12:00:00.123456+09:00"))
			.andExpect(jsonPath("$.contract.id").value(claim.contractId()))
			.andExpect(jsonPath("$.contract.termsText").value("가입 당시 약관"))
			.andExpect(jsonPath("$.contract.status").value("ACTIVE"))
			.andExpect(jsonPath("$.contract.coverageFrom").value("2026-11-01T09:00:00+09:00"))
			.andExpect(jsonPath("$.intakeSource.eventId").value(claim.eventId()))
			.andExpect(jsonPath("$.intakeSource.weatherReasonCode").value("RAIN"))
			.andExpect(jsonPath("$.intakeSource.occurredAt").value("2026-11-24T09:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedWorkLocation").value("약정 당시 농장"))
			.andExpect(jsonPath("$.work.agreedStartAt").value("2026-11-25T08:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedTimeZone").value("GMT+9"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"\"\"", "\"UNKNOWN\"", "0", "true", "[]", "{}"})
	void invalidStoredWorkGroupFailsWithTheDefinedDataError(String raw) throws Exception {
		var claim = claim(one, "REVIEWING");
		ObjectNode work = json.readValue(claim.snapshot(), ObjectNode.class);
		work.set("agreedWorkGroupId", json.readTree(raw));
		String stored = json.writeValueAsString(work);
		jdbc.update("update claim_case set work_snapshot=? where id=?", stored, claim.id());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("CLAIM_DATA_INVALID"));
		// 조회 실패가 저장값을 정정하거나 기본 작업군으로 덮어쓰지 않는다.
		assertThat(json.readTree(jdbc.queryForObject("select work_snapshot from claim_case where id=?", String.class,
			claim.id()))).isEqualTo(work);
	}

	@Test
	void preservesTheFirstClaimEvidenceWhenAnotherSourceVersionArrives() throws Exception {
		var claim = claim(one, "REVIEWING");
		jdbc.update("""
			insert into platform_work_event (platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,reason_detail,occurred_at,source_updated_at,received_at,intake_next_attempt_at,source_payload,work_snapshot)
			select platform_link_id,source_change_id,'2',platform_assignment_id,event_type,reason_code,'later version',occurred_at,source_updated_at,received_at,intake_next_attempt_at,
			'{"weatherReasonCode":"HEAT"}','{"agreedWorkLocation":"나중 농장"}' from platform_work_event where id=?
			""", claim.eventId());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.intakeSource.sourceVersion").value("1"))
			.andExpect(jsonPath("$.intakeSource.weatherReasonCode").value("RAIN"))
			.andExpect(jsonPath("$.work.agreedWorkLocation").value("약정 당시 농장"));
	}

	@Test
	void historyIsClaimScopedAndPaginatedWithNullableAutomaticActor() throws Exception {
		Fixture a = claim(one, "REVIEWING"), b = claim(two, "REVIEWING");
		for (int n = 0; n < 2; n++)
			jdbc.update(
				"insert into claim_history (claim_case_id,action,to_status,reason,created_at) values (?,'REVIEW_NOTE','REVIEWING',?,'2026-11-28 03:00:00')",
				a.id(), "검토 기록 " + n);
		String first = mvc.perform(get(ROOT + "/" + a.id() + "/history").session(admin.session()).param("limit", "2"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.hasMore").value(true))
			.andReturn()
			.getResponse()
			.getContentAsString();
		mvc.perform(get(ROOT + "/" + a.id() + "/history").session(admin.session())
				.param("beforeId", Long.toString(number(first, "$.nextBeforeId"))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].action").value("AUTO_RECEIVED"))
			.andExpect(jsonPath("$.items[0].actorId").isEmpty())
			.andExpect(jsonPath("$.items[0].assessmentId").isEmpty());
		mvc.perform(get(ROOT + "/" + b.id() + "/history").session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1));
	}

	@Test
	void adminAccessIsRequiredAndCurrentDatabaseRoleIsRechecked() throws Exception {
		var claim = claim(one, "REVIEWING");
		for (String path : List.of(ROOT, ROOT + "/" + claim.id(), ROOT + "/" + claim.id() + "/history")) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
			mvc.perform(get(path).session(one.session())).andExpect(status().isForbidden());
			mvc.perform(get(path).session(two.session())).andExpect(status().isForbidden());
		}
		jdbc.update("update member set role='WORKER' where id=?", admin.id());
		for (String path : List.of(ROOT, ROOT + "/" + claim.id(), ROOT + "/" + claim.id() + "/history"))
			mvc.perform(get(path).session(admin.session())).andExpect(status().isForbidden());
	}

	@Test
	void queryDoesNotChangeClaimsEventsContractsOrHistoryAndMutationRoutesStayBlocked() throws Exception {
		var claim = claim(one, "REVIEWING");
		var claimBefore = jdbc.queryForMap("select * from claim_case where id=?", claim.id());
		var eventBefore = jdbc.queryForMap("select * from platform_work_event where id=?", claim.eventId());
		var contractBefore = jdbc.queryForMap("select * from insurance_contract where id=?", claim.contractId());
		var historyBefore = jdbc.queryForList("select * from claim_history where claim_case_id=? order by id",
			claim.id());
		for (String path : List.of(ROOT, ROOT + "/" + claim.id(), ROOT + "/" + claim.id() + "/history"))
			mvc.perform(get(path).session(admin.session())).andExpect(status().isOk());
		mvc.perform(post(ROOT).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
		mvc.perform(patch(ROOT + "/" + claim.id()).session(admin.session()).with(csrf()))
			.andExpect(status().isForbidden());
		assertThat(jdbc.queryForMap("select * from claim_case where id=?", claim.id())).isEqualTo(claimBefore);
		assertThat(jdbc.queryForMap("select * from platform_work_event where id=?", claim.eventId())).isEqualTo(
			eventBefore);
		assertThat(jdbc.queryForMap("select * from insurance_contract where id=?", claim.contractId())).isEqualTo(
			contractBefore);
		assertThat(
			jdbc.queryForList("select * from claim_history where claim_case_id=? order by id", claim.id())).isEqualTo(
			historyBefore);
	}

	@Test
	void adminRejectionIsRecordedOnceAndVisibleToTheClaimOwner() throws Exception {
		var claim = claim(one, "REVIEWING");
		String reject = ROOT + "/" + claim.id() + "/reject";
		String body = json.writeValueAsString(
			Map.of("reason", "  보장 범위를 벗어난 취소입니다.  ", "expectedUpdatedAt", updated(claim)));
		mvc.perform(post(reject).session(admin.session()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isForbidden());
		mvc.perform(
				post(reject).session(one.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isForbidden());
		mvc.perform(post(reject).session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"  \"}")).andExpect(status().isBadRequest());
		mvc.perform(
				post(reject).session(admin.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isNoContent());
		mvc.perform(
				post(reject).session(admin.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLAIM_STATE_CHANGED"));
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].action").value("REJECT"))
			.andExpect(jsonPath("$.items[0].fromStatus").value("REVIEWING"))
			.andExpect(jsonPath("$.items[0].toStatus").value("REJECTED"))
			.andExpect(jsonPath("$.items[0].actorId").value(admin.id()));
		mvc.perform(get("/api/claims").session(one.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].status").value("REJECTED"));
		mvc.perform(get("/api/claims/" + claim.id()).session(one.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.rejectionReason").value("보장 범위를 벗어난 취소입니다."))
			.andExpect(jsonPath("$.actorId").doesNotExist());
		mvc.perform(get("/api/claims/" + claim.id()).session(two.session())).andExpect(status().isNotFound());
	}

	@Test
	void legacyMissingCoordinatesAndSourceJsonRemainExplicitlyUnavailable() throws Exception {
		var claim = claim(one, "REVIEWING");
		ObjectNode work = json.readValue(claim.snapshot(), ObjectNode.class);
		work.remove("agreedLatitude");
		work.remove("agreedLongitude");
		jdbc.update("update claim_case set work_snapshot=? where id=?", json.writeValueAsString(work), claim.id());
		jdbc.update("update platform_work_event set source_payload=null where id=?", claim.eventId());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.work.agreedLatitude").isEmpty())
			.andExpect(jsonPath("$.work.agreedLongitude").isEmpty())
			.andExpect(jsonPath("$.intakeSource.weatherReasonCode").isEmpty());
	}

	@Test
	void revokedLinkAndExpiredContractDoNotHidePastClaimsOrRewriteStoredStatus() throws Exception {
		var claim = claim(one, "REVIEWING");
		jdbc.update("update platform_link set revoked_at='2026-11-27 00:00:00' where id=?", claim.linkId());
		jdbc.update("update insurance_contract set coverage_to='2026-11-26 00:00:00' where id=?", claim.contractId());
		mvc.perform(get(ROOT).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1));
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.contract.status").value("EXPIRED"));
		assertThat(jdbc.queryForObject("select status from insurance_contract where id=?", String.class,
			claim.contractId())).isEqualTo("ACTIVE");
		jdbc.update(
			"update insurance_contract set coverage_from='2026-12-01 00:00:00',coverage_to='2027-02-01 00:00:00' where id=?",
			claim.contractId());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.contract.status").value("PENDING"));
	}

	@Test
	void inconsistentContractAndEventOwnersAreNotCombinedIntoAValidView() throws Exception {
		var claim = claim(one, "REVIEWING");
		jdbc.update("update insurance_contract set member_id=? where id=?", two.id(), claim.contractId());
		mvc.perform(get(ROOT).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("CLAIM_NOT_FOUND"));
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session()))
			.andExpect(status().isNotFound());
	}

	@Test
	void identityColumnsAndUnknownSnapshotOrPayloadFieldsAreNeverForwarded() throws Exception {
		var claim = claim(one, "REVIEWING");
		String secret = "private-identity-extra";
		String encrypted = cipher.encrypt(one.id(), IdentityType.FOREIGN_REGISTRATION_NUMBER, "9001015000000");
		jdbc.update(
			"update member set nationality_type='FOREIGN',identity_type='FOREIGN_REGISTRATION_NUMBER',identity_number_ciphertext=?,phone='01099999999' where id=?",
			encrypted, one.id());
		ObjectNode work = json.readValue(claim.snapshot(), ObjectNode.class);
		work.put("identityNumber", secret)
			.put("residentRegistrationNumber", secret)
			.put("identity_number_ciphertext", encrypted);
		jdbc.update("update claim_case set work_snapshot=? where id=?", json.writeValueAsString(work), claim.id());
		jdbc.update("update platform_work_event set source_payload=? where id=?",
			json.writeValueAsString(Map.of("weatherReasonCode", "RAIN", "identityNumber", secret)), claim.eventId());
		for (String path : List.of(ROOT, ROOT + "/" + claim.id(), ROOT + "/" + claim.id() + "/history")) {
			String body = mvc.perform(get(path).session(admin.session()))
				.andExpect(status().isOk())
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(body).doesNotContain(secret, encrypted, "identityNumber", "residentRegistrationNumber",
				"identity_number_ciphertext", "passwordHash", "phone");
		}
	}

	@Test
	void invalidStoredWorkOrPayloadFailsSafelyWhileMetadataAndHistoryStillWork() throws Exception {
		var claim = claim(one, "REVIEWING");
		for (String invalid : List.of("[]", "{\"identityNumber\":\"private-invalid-data\"}",
			claim.snapshot().replace("2026-11-25T08:00:00+09:00", "bad-time"))) {
			jdbc.update("update claim_case set work_snapshot=? where id=?", invalid, claim.id());
			String body = mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
				.andExpect(status().isInternalServerError())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.code").value("CLAIM_DATA_INVALID"))
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(body).doesNotContain("private-invalid-data", "bad-time");
		}
		mvc.perform(get(ROOT).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1));
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session())).andExpect(status().isOk());
		jdbc.update("update claim_case set work_snapshot=? where id=?", claim.snapshot(), claim.id());
		jdbc.update(
			"update platform_work_event set source_payload='{\"weatherReasonCode\":{\"privateField\":\"private-invalid-data\"}}' where id=?",
			claim.eventId());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("CLAIM_DATA_INVALID"));
	}

	@Test
	void missingClaimsAndInvalidIdentifiersAndPageParametersHaveDefinedErrors() throws Exception {
		var claim = claim(one, "REVIEWING");
		for (String id : List.of("0", "-1", "01", "abc", "9223372036854775808")) {
			mvc.perform(get(ROOT + "/" + id).session(admin.session()))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CLAIM_ID"));
			mvc.perform(get(ROOT + "/" + id + "/history").session(admin.session())).andExpect(status().isBadRequest());
		}
		mvc.perform(get(ROOT + "/99999999").session(admin.session())).andExpect(status().isNotFound());
		mvc.perform(get(ROOT + "/99999999/history").session(admin.session())).andExpect(status().isNotFound());
		for (String[] query : new String[][] {{"limit", "0"}, {"limit", "101"}, {"beforeId", "0"}, {"memberId", "-1"},
			{"status", ""}, {"status", "invalid status"}})
			mvc.perform(get(ROOT).session(admin.session()).param(query[0], query[1]))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CLAIM_QUERY"));
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session()).param("limit", "101"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void workersKeepTheirOriginalOwnedEndpointsAndAdminsUseTheirSeparateEndpoints() throws Exception {
		Fixture a = claim(one, "REVIEWING"), b = claim(two, "REVIEWING");
		mvc.perform(get("/api/claims").session(one.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(a.id()));
		mvc.perform(get("/api/claims/" + b.id()).session(one.session())).andExpect(status().isNotFound());
		mvc.perform(get("/api/claims/" + a.id()).session(admin.session())).andExpect(status().isForbidden());
		mvc.perform(get(ROOT + "/" + b.id()).session(admin.session())).andExpect(status().isOk());
	}

	@Test
	void numericListBindingFailuresHaveTheSameFixedQueryErrorWithoutEchoingInput() throws Exception {
		for (String[] query : new String[][] {{"limit", "abc"}, {"limit", "1.5"}, {"limit", "2147483648"},
			{"limit", "-2147483649"}, {"memberId", "not-a-number"}, {"memberId", "9223372036854775808"},
			{"memberId", "-9223372036854775809"}, {"beforeId", "private-input"}, {"beforeId", "9223372036854775808"},
			{"beforeId", "-9223372036854775809"}}) {
			String body = mvc.perform(get(ROOT).session(admin.session()).param(query[0], query[1]))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CLAIM_QUERY"))
				.andExpect(jsonPath("$.message").value("Invalid claim list query"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(body).doesNotContain(query[1]);
		}
		// 다른 컨트롤러의 숫자 변환 오류까지 관리자 접수 오류 코드로 바꾸지 않는다.
		String other = mvc.perform(
				get("/api/admin/weather/collection-jobs").session(admin.session()).param("limit", "abc"))
			.andExpect(status().isBadRequest())
			.andReturn()
			.getResponse()
			.getContentAsString();
		assertThat(other).doesNotContain("INVALID_CLAIM_QUERY");
	}

	@Test
	void numericHistoryBindingFailuresHaveTheSameFixedQueryErrorWithoutEchoingInput() throws Exception {
		var claim = claim(one, "REVIEWING");
		for (String[] query : new String[][] {{"limit", "not-a-number"}, {"limit", "1.5"}, {"limit", "2147483648"},
			{"limit", "-2147483649"}, {"beforeId", "private-input"}, {"beforeId", "9223372036854775808"},
			{"beforeId", "-9223372036854775809"}}) {
			String body = mvc.perform(
					get(ROOT + "/" + claim.id() + "/history").session(admin.session()).param(query[0], query[1]))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_CLAIM_QUERY"))
				.andExpect(jsonPath("$.message").value("Invalid claim list query"))
				.andExpect(header().string("Cache-Control", "no-store"))
				.andReturn()
				.getResponse()
				.getContentAsString();
			assertThat(body).doesNotContain(query[1]);
		}
	}

	@Test
	void emptyListsAndMissingHistoryAreNotReplacedWithInventedRecords() throws Exception {
		mvc.perform(get(ROOT).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.hasMore").value(false))
			.andExpect(jsonPath("$.nextBeforeId").isEmpty());
		var claim = claim(one, "REVIEWING");
		jdbc.update("delete from claim_history where claim_case_id=?", claim.id());
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void mismatchedWorkIdentityOrPartialCoordinatesAreRejectedWithoutLeakingData() throws Exception {
		var claim = claim(one, "REVIEWING");
		for (String field : List.of("assignmentId", "workerId", "agreedLongitude")) {
			ObjectNode work = json.readValue(claim.snapshot(), ObjectNode.class);
			if (field.equals("agreedLongitude"))
				work.remove(field);
			else
				work.put(field, 999999);
			String snapshot = json.writeValueAsString(work);
			jdbc.update("update claim_case set work_snapshot=? where id=?", snapshot, claim.id());
			mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
				.andExpect(status().isInternalServerError())
				.andExpect(jsonPath("$.code").value("CLAIM_DATA_INVALID"));
			assertThat(json.readTree(
				jdbc.queryForObject("select work_snapshot from claim_case where id=?", String.class,
					claim.id()))).isEqualTo(work);
		}
	}

	@Test
	void storedUtcAndForeignOffsetWorkTimesArePresentedInGmt9WithoutRewritingEvidence() throws Exception {
		var claim = claim(one, "REVIEWING");
		ObjectNode work = json.readValue(claim.snapshot(), ObjectNode.class);
		work.put("confirmedAt", "2026-11-20T00:00:00Z")
			.put("agreedStartAt", "2026-11-24T18:00:00-05:00")
			.put("agreedEndAt", "2026-11-25T08:00:00Z")
			.put("agreedBreakStartAt", "2026-11-25T03:00:00.123456Z")
			.put("agreedBreakEndAt", "2026-11-24T23:30:00-05:00");
		String original = json.writeValueAsString(work);
		// 원문을 수정하는 테스트 설정에서도 ON UPDATE 자동 시각 대신 기대할 UTC 시각을 명시한다.
		jdbc.update("update claim_case set work_snapshot=?,updated_at=? where id=?", original,
			LocalDateTime.ofInstant(NOW, ZoneOffset.UTC), claim.id());
		var before = jdbc.queryForMap("select * from claim_case where id=?", claim.id());
		mvc.perform(get(ROOT + "/" + claim.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.work.confirmedAt").value("2026-11-20T09:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedStartAt").value("2026-11-25T08:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedEndAt").value("2026-11-25T17:00:00+09:00"))
			.andExpect(jsonPath("$.work.agreedBreakStartAt").value("2026-11-25T12:00:00.123456+09:00"))
			.andExpect(jsonPath("$.work.agreedBreakEndAt").value("2026-11-25T13:30:00+09:00"));
		mvc.perform(get(ROOT).session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].updatedAt").value("2026-11-28T12:00:00.123456+09:00"));
		mvc.perform(get(ROOT + "/" + claim.id() + "/history").session(admin.session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].createdAt").value("2026-11-28T12:00:00.123456+09:00"));
		assertThat(jdbc.queryForMap("select * from claim_case where id=?", claim.id())).isEqualTo(before);
	}

	private String updated(Fixture f) throws Exception {
		String body = mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return JsonPath.read(body, "$.claim.updatedAt");
	}

	private String reviewBody(Fixture f) throws Exception {
		return json.writeValueAsString(Map.of("reason", "  검토 근거  ", "expectedUpdatedAt", updated(f)));
	}

	@Test
	void holdAndResumeArePersistedWithHistoryAndRejectStaleReplays() throws Exception {
		var f = claim(one, "REVIEWING");
		String initial = reviewBody(f);
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(initial)).andExpect(status().isNoContent());
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.claim.status").value("ON_HOLD"));
		mvc.perform(get("/api/claims/" + f.id()).session(one.session()))
			.andExpect(jsonPath("$.claim.status").value("ON_HOLD"));
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(initial)).andExpect(status().isConflict());
		mvc.perform(post(ROOT + "/" + f.id() + "/resume").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reviewBody(f))).andExpect(status().isNoContent());
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(initial)).andExpect(status().isConflict());
		mvc.perform(get(ROOT + "/" + f.id() + "/history").session(admin.session()))
			.andExpect(jsonPath("$.items.length()").value(3))
			.andExpect(jsonPath("$.items[0].action").value("RESUME"))
			.andExpect(jsonPath("$.items[1].action").value("HOLD"))
			.andExpect(jsonPath("$.items[1].fromStatus").value("REVIEWING"))
			.andExpect(jsonPath("$.items[1].toStatus").value("ON_HOLD"))
			.andExpect(jsonPath("$.items[1].actorId").value(admin.id()))
			.andExpect(jsonPath("$.items[1].reason").value("검토 근거"));
		assertThat(jdbc.queryForObject("select count(*) from insurance_payout", Long.class)).isZero();
	}

	@Test
	void reviewActionsRequireAdminCsrfReasonAndUnchangedState() throws Exception {
		var f = claim(one, "REVIEWING");
		String body = reviewBody(f);
		for (String action : List.of("hold", "resume", "approve")) {
			String url = ROOT + "/" + f.id() + "/" + action;
			mvc.perform(post(url).session(admin.session()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isForbidden());
			mvc.perform(
					post(url).session(one.session()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isForbidden());
			mvc.perform(post(url).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isUnauthorized());
		}
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\" \"}")).andExpect(status().isBadRequest());
		jdbc.update("update member set role='WORKER' where id=?", admin.id());
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isForbidden());
	}

	private long assessment(Fixture f, int revision, String target, String score, String state) throws Exception {
		var work = json.readValue(f.snapshot(), ObjectNode.class).put("agreedWorkGroupId", "OPEN_FIELD_HARVEST");
		jdbc.update("update claim_case set work_snapshot=? where id=?", json.writeValueAsString(work), f.id());
		long station = jdbc.queryForObject("select id from weather_station order by id limit 1", Long.class);
		return insert("""
				insert into risk_assessment(claim_case_id,revision_no,work_event_id,station_id,window_start_at,window_end_at,
				    weather_features_json,data_quality_json,rule_version,index_results_json,calculated_amount,decision_reason,calculated_at)
				values (?,?,?,?,'2026-11-25 00:00:00','2026-11-25 08:00:00','{}','{}','test-model',?,999999,'model result','2026-11-28 03:00:00')
				""", f.id(), revision, f.eventId(), station,
			"{\"target_index\":\"" + target + "\",\"score\":" + score + ",\"status\":\"" + state
				+ "\",\"claim_calculation\":{\"status\":\"PAYABLE\"}}");
	}

	private long band(String target, int from, int to, long amount) {
		return insert("""
			insert into claim_payout_band(product_version_id,work_group_id,target_index,score_from,score_to,amount_krw,rule_version)
			values (?,'OPEN_FIELD_HARVEST',?,?,?,?,'payout-test-v1')
			""", versionId, target, from, to, amount);
	}

	private String approvalBody(Fixture f, long assessment, long band, long amount) throws Exception {
		return json.writeValueAsString(
			Map.of("reason", "산정 근거 확인", "expectedUpdatedAt", updated(f), "assessmentId", assessment, "payoutBandId",
				band, "expectedAmount", amount, "expectedRuleVersion",
				jdbc.queryForObject("select rule_version from claim_payout_band where id=?", String.class, band)));
	}

	@Test
	void approvalNeedsPersistedCalculatedScoreAndRegisteredUnambiguousPayoutTable() throws Exception {
		var f = claim(one, "REVIEWING");
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ready").value(false))
			.andExpect(jsonPath("$.review.blockedReason").value("MODEL_RESULT_MISSING"));
		long a = assessment(f, 1, "R1", "82.4", "CALCULATED");
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("PAYOUT_TABLE_MISSING"));
		long b = band("R1", 80, 100, 99610);
		band("R1", 70, 90, 56920);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("PAYOUT_TABLE_AMBIGUOUS"));
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(f, a, b, 99610))).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
	}

	@Test
	void approvalUsesSelectedIndexPayoutBandAndPersistsAnImmutableDecisionWithoutPayment() throws Exception {
		var f = claim(one, "REVIEWING");
		long a = assessment(f, 1, "R1", "80", "CALCULATED");
		band("R1", 0, 80, 28460);
		long b = band("R1", 80, 100, 99610);
		band("R2", 0, 100, 1);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ready").value(true))
			.andExpect(jsonPath("$.review.amount").value(99610))
			.andExpect(jsonPath("$.review.targetIndex").value("R1"));
		String body = approvalBody(f, a, b, 99610);
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isNoContent());
		jdbc.update("update claim_payout_band set amount_krw=1 where id=?", b);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.claim.status").value("APPROVED"))
			.andExpect(jsonPath("$.review.approved").value(true))
			.andExpect(jsonPath("$.review.amount").value(99610));
		mvc.perform(get("/api/claims/" + f.id()).session(one.session()))
			.andExpect(jsonPath("$.claim.status").value("APPROVED"));
		mvc.perform(get(ROOT + "/" + f.id() + "/history").session(admin.session()))
			.andExpect(jsonPath("$.items[0].action").value("APPROVE"))
			.andExpect(jsonPath("$.items[0].assessmentId").value(a))
			.andExpect(jsonPath("$.items[0].actorId").value(admin.id()));
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("select amount_krw from claim_approval where claim_case_id=?", Long.class,
			f.id())).isEqualTo(99610);
		Map<String, Object> payout = jdbc.queryForMap("""
			select id, approved_assessment_id, amount, status, paid_at
			from insurance_payout
			where claim_case_id = ?
			""", f.id());

		assertThat(((Number)payout.get("approved_assessment_id")).longValue()).isEqualTo(a);
		assertThat(((Number)payout.get("amount")).longValue()).isEqualTo(99_610L);
		assertThat(payout.get("status")).isEqualTo("READY");
		assertThat(payout.get("paid_at")).isNull();

		assertThat(jdbc.queryForObject("""
			select count(*)
			from insurance_payout
			where claim_case_id = ?
			""", Long.class, f.id())).isEqualTo(1L);
	}

	@Test
	void changedAmountAndLatestPendingResultBlockApprovalWithoutFallingBack() throws Exception {
		var f = claim(one, "REVIEWING");
		long a = assessment(f, 1, "R1", "90", "CALCULATED"), b = band("R1", 0, 100, 99610);
		String body = approvalBody(f, a, b, 99610);
		jdbc.update("update claim_payout_band set amount_krw=56920 where id=?", b);
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("APPROVAL_RESULT_CHANGED"));
		assessment(f, 2, "R1", "90", "PENDING");
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("MODEL_RESULT_NOT_READY"));
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
	}

	@Test
	void wrongIndexMismatchedClaimAndPendingQualityCannotApprove() throws Exception {
		var f = claim(one, "REVIEWING");
		long a = assessment(f, 1, "R2", "90", "CALCULATED");
		long b = band("R1", 0, 100, 99610);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("MODEL_RESULT_NOT_READY"));
		jdbc.update("update risk_assessment set index_results_json=? where id=?",
			"{\"status\":\"CALCULATED\",\"target_index\":\"R1\",\"score\":90,\"claim_case_id\":999999}", a);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("MODEL_RESULT_NOT_READY"));
		jdbc.update("update risk_assessment set index_results_json=?,data_quality_json=? where id=?",
			"{\"status\":\"CALCULATED\",\"target_index\":\"R1\",\"score\":90}", "{\"missing_features\":[\"rain\"]}", a);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("MODEL_QUALITY_PENDING"));
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(f, a, b, 99610))).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
	}

	@Test
	void rejectionFromBeforeHoldAndResumeCannotChangeTheRestoredReviewingClaim() throws Exception {
		var f = claim(one, "REVIEWING");
		var otherAdmin = account("다른 관리자", true);
		String stale = reviewBody(f);
		mvc.perform(post(ROOT + "/" + f.id() + "/reject").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"토큰 없는 요청\"}")).andExpect(status().isBadRequest());
		mvc.perform(post(ROOT + "/" + f.id() + "/hold").session(otherAdmin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reviewBody(f))).andExpect(status().isNoContent());
		mvc.perform(post(ROOT + "/" + f.id() + "/resume").session(otherAdmin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reviewBody(f))).andExpect(status().isNoContent());
		var before = jdbc.queryForMap("select * from claim_case where id=?", f.id());
		var events = jdbc.queryForList("select * from claim_history where claim_case_id=? order by id", f.id());
		mvc.perform(post(ROOT + "/" + f.id() + "/reject").session(admin.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(stale))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CLAIM_STATE_CHANGED"));
		assertThat(jdbc.queryForMap("select * from claim_case where id=?", f.id())).isEqualTo(before);
		assertThat(
			jdbc.queryForList("select * from claim_history where claim_case_id=? order by id", f.id())).isEqualTo(
			events);
		mvc.perform(post(ROOT + "/" + f.id() + "/reject").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(reviewBody(f))).andExpect(status().isNoContent());
	}

	@Test
	void changingOnlyThePayoutPolicyVersionInvalidatesTheApprovalConfirmation() throws Exception {
		var f = claim(one, "REVIEWING");
		long a = assessment(f, 1, "R1", "90", "CALCULATED"), b = band("R1", 0, 100, 99610);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ruleVersion").value("payout-test-v1"));
		String body = approvalBody(f, a, b, 99610);
		jdbc.update("update claim_payout_band set rule_version='payout-test-v2' where id=?", b);
		var before = jdbc.queryForMap("select * from claim_case where id=?", f.id());
		var events = jdbc.queryForList("select * from claim_history where claim_case_id=? order by id", f.id());
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("APPROVAL_RESULT_CHANGED"));
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
		assertThat(jdbc.queryForMap("select * from claim_case where id=?", f.id())).isEqualTo(before);
		assertThat(
			jdbc.queryForList("select * from claim_history where claim_case_id=? order by id", f.id())).isEqualTo(
			events);
		mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(f, a, b, 99610))).andExpect(status().isNoContent());
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ruleVersion").value("payout-test-v2"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"APPROVED", "PAID"})
	void completedClaimsWithoutApprovalSnapshotsNeverUseTheCurrentPayoutTable(String state) throws Exception {
		var f = claim(one, state);
		assessment(f, 1, "R1", "90", "CALCULATED");
		long b = band("R1", 0, 100, 99610);
		for (long amount : List.of(99610L, 56920L)) {
			jdbc.update("update claim_payout_band set amount_krw=? where id=?", amount, b);
			mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.claim.status").value(state))
				.andExpect(jsonPath("$.review.ready").value(false))
				.andExpect(jsonPath("$.review.approved").value(false))
				.andExpect(jsonPath("$.review.amount").isEmpty())
				.andExpect(jsonPath("$.review.blockedReason").value("APPROVAL_RECORD_MISSING"));
		}
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
	}

	@Test
	void annualLimitReservesApprovedAmountsAndClipsTheFinalApproval() throws Exception {
		jdbc.update("update product_version set payout_rules_json='{\"annualAmountLimit\":150000}' where id=?",
			versionId);
		var first = claim(one, "REVIEWING");
		var second = claim(one, "REVIEWING");
		var third = claim(one, "REVIEWING");
		long a = assessment(first, 1, "R1", "90", "CALCULATED"), other = assessment(second, 1, "R1", "90",
			"CALCULATED");
		assessment(third, 1, "R1", "90", "CALCULATED");
		long b = band("R1", 0, 100, 99610);
		String stale = approvalBody(second, other, b, 99610);
		mvc.perform(post(ROOT + "/" + first.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(first, a, b, 99610))).andExpect(status().isNoContent());
		mvc.perform(get(ROOT + "/" + second.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.scheduledAmount").value(99610))
			.andExpect(jsonPath("$.review.annualLimit").value(150000))
			.andExpect(jsonPath("$.review.annualRemaining").value(50390))
			.andExpect(jsonPath("$.review.amount").value(50390));
		mvc.perform(post(ROOT + "/" + second.id() + "/approve").session(admin.session())
				.with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(stale))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("APPROVAL_RESULT_CHANGED"));
		mvc.perform(post(ROOT + "/" + second.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(second, other, b, 50390))).andExpect(status().isNoContent());
		mvc.perform(get(ROOT + "/" + third.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("ANNUAL_LIMIT_EXHAUSTED"));
		mvc.perform(get(ROOT + "/" + second.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.approved").value(true))
			.andExpect(jsonPath("$.review.amount").value(50390))
			.andExpect(jsonPath("$.review.annualRemaining").value(50390));
		assertThat(jdbc.queryForObject("select sum(amount_krw) from claim_approval", Long.class)).isEqualTo(150000);
		assertThat(jdbc.queryForObject("select count(*) from insurance_payout", Long.class)).isEqualTo(2L);

		assertThat(jdbc.queryForObject("select sum(amount) from insurance_payout", Long.class)).isEqualTo(150_000L);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from insurance_payout
			where status = 'READY' and paid_at is null
			""", Long.class)).isEqualTo(2L);
	}

	@Test
	void concurrentDifferentAdminsCannotReserveBeyondOneContractLimit() throws Exception {
		jdbc.update("update product_version set payout_rules_json='{\"annualAmountLimit\":150000}' where id=?",
			versionId);
		var first = claim(one, "REVIEWING");
		var second = claim(one, "REVIEWING");
		var otherAdmin = account("동시 심사 관리자", true);
		long a = assessment(first, 1, "R1", "90", "CALCULATED"), other = assessment(second, 1, "R1", "90",
			"CALCULATED"), b = band("R1", 0, 100, 99610);
		String body1 = approvalBody(first, a, b, 99610), body2 = approvalBody(second, other, b, 99610);
		var start = new java.util.concurrent.CountDownLatch(1);
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var left = pool.submit(() -> {
				start.await();
				return mvc.perform(post(ROOT + "/" + first.id() + "/approve").session(admin.session())
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body1)).andReturn().getResponse().getStatus();
			});
			var right = pool.submit(() -> {
				start.await();
				return mvc.perform(post(ROOT + "/" + second.id() + "/approve").session(otherAdmin.session())
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body2)).andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(List.of(left.get(30, java.util.concurrent.TimeUnit.SECONDS),
				right.get(30, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(204, 409);
		}
		assertThat(jdbc.queryForObject("select sum(amount_krw) from claim_approval", Long.class)).isEqualTo(99610);
	}

	@Test
	void annualLimitDoesNotTreatUnknownHistoricalApprovalAsZero() throws Exception {
		jdbc.update("update product_version set payout_rules_json='{\"annualAmountLimit\":23906400}' where id=?",
			versionId);
		claim(one, "APPROVED");
		var current = claim(one, "REVIEWING");
		assessment(current, 1, "R1", "90", "CALCULATED");
		band("R1", 0, 100, 99610);
		mvc.perform(get(ROOT + "/" + current.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ready").value(false))
			.andExpect(jsonPath("$.review.blockedReason").value("CONTRACT_APPROVAL_AMOUNT_UNKNOWN"));
	}

	@Test
	void dailyApprovalReservesOneConfirmedAssignmentAndPreservesTheOtherClaim() throws Exception {
		dailyPolicy();
		var first = claim(one, "REVIEWING");
		var second = claim(one, "REVIEWING");
		long a = assessment(first, 1, "R1", "90", "CALCULATED"), other = assessment(second, 1, "R1", "90",
			"CALCULATED"), b = band("R1", 0, 100, 99610);
		String stale = approvalBody(second, other, b, 99610);
		mvc.perform(post(ROOT + "/" + first.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(first, a, b, 99610))).andExpect(status().isNoContent());
		mvc.perform(get(ROOT + "/" + first.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.workDate").value("2026-11-25"))
			.andExpect(jsonPath("$.review.representativeAssignmentId").value(
				json.readTree(first.snapshot()).get("assignmentId").longValue()));
		mvc.perform(get(ROOT + "/" + second.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.blockedReason").value("DAILY_ALREADY_APPROVED"));
		mvc.perform(post(ROOT + "/" + second.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(stale)).andExpect(status().isConflict());
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isEqualTo(1);
		assertThat(
			jdbc.queryForObject("select status from claim_case where id=?", String.class, second.id())).isEqualTo(
			"REVIEWING");
		assertThat(jdbc.queryForObject("select count(*) from claim_history where claim_case_id=?", Long.class,
			second.id())).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	void concurrentDailyApprovalUsesConfirmedWorkDatesAcrossDifferentAdmins(boolean differentDates) throws Exception {
		dailyPolicy();
		var first = claim(one, "REVIEWING");
		var second = claim(one, "REVIEWING");
		var otherAdmin = account("일별 동시 심사", true);
		long a = assessment(first, 1, "R1", "90", "CALCULATED"), other = assessment(second, 1, "R1", "90",
			"CALCULATED"), b = band("R1", 0, 100, 99610);
		// assessment() prepares the work snapshot too, so change the date after preparing model evidence.
		if (differentDates)
			jdbc.update("update claim_case set work_snapshot=? where id=?",
				second.snapshot().replace("2026-11-25", "2026-11-26"), second.id());
		String body1 = approvalBody(first, a, b, 99610), body2 = approvalBody(second, other, b, 99610);
		var start = new java.util.concurrent.CountDownLatch(1);
		try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
			var left = pool.submit(() -> {
				start.await();
				return mvc.perform(post(ROOT + "/" + first.id() + "/approve").session(admin.session())
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body1)).andReturn().getResponse().getStatus();
			});
			var right = pool.submit(() -> {
				start.await();
				return mvc.perform(post(ROOT + "/" + second.id() + "/approve").session(otherAdmin.session())
					.with(csrf())
					.contentType(MediaType.APPLICATION_JSON)
					.content(body2)).andReturn().getResponse().getStatus();
			});
			start.countDown();
			assertThat(List.of(left.get(30, java.util.concurrent.TimeUnit.SECONDS),
				right.get(30, java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrderElementsOf(
				differentDates ? List.of(204, 204) : List.of(204, 409));
		}
		assertThat(jdbc.queryForObject("select sum(amount_krw) from claim_approval", Long.class)).isEqualTo(
			differentDates ? 199220 : 99610);
	}

	@ParameterizedTest
	@ValueSource(strings = {"UTC", "GMT+8"})
	void dailyApprovalDoesNotGuessAnUnconfirmedKoreanWorkDate(String zone) throws Exception {
		dailyPolicy();
		var f = claim(one, "REVIEWING");
		assessment(f, 1, "R1", "90", "CALCULATED");
		band("R1", 0, 100, 99610);
		jdbc.update("update claim_case set work_snapshot=? where id=?", f.snapshot().replace("GMT+9", zone), f.id());
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.ready").value(false))
			.andExpect(jsonPath("$.review.blockedReason").value("DAILY_WORK_UNCONFIRMED"));
	}

	private void dailyPolicy() {
		jdbc.update(
			"update product_version set payout_rules_json='{\"annualAmountLimit\":23906400,\"dailyClaimLimit\":1}' where id=?",
			versionId);
	}

	@Test
	void heatUsesR2AndUpperBound100AndHistoryFailureRollsBackApproval() throws Exception {
		var f = claim(one, "REVIEWING");
		jdbc.update("update platform_work_event set source_payload='{\"weatherReasonCode\":\"HEAT\"}' where id=?",
			f.eventId());
		long a = assessment(f, 1, "R2", "100", "CALCULATED"), b = band("R2", 80, 100, 99610);
		mvc.perform(get(ROOT + "/" + f.id()).session(admin.session()))
			.andExpect(jsonPath("$.review.targetIndex").value("R2"))
			.andExpect(jsonPath("$.review.amount").value(99610));
		String body = approvalBody(f, a, b, 99610);
		doThrow(new IllegalStateException("history write failed")).when(history).saveAndFlush(any(ClaimHistory.class));
		assertThatThrownBy(() -> mvc.perform(post(ROOT + "/" + f.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body))).hasRootCauseInstanceOf(IllegalStateException.class);
		assertThat(jdbc.queryForObject("select status from claim_case where id=?", String.class, f.id())).isEqualTo(
			"REVIEWING");
		assertThat(jdbc.queryForObject("select count(*) from claim_approval", Long.class)).isZero();
	}

	private Fixture claim(Account owner, String status) throws Exception {
		int assignment = ++sequence;
		long worker = owner.id() + 10000L;
		var links = jdbc.queryForList("select id from platform_link where member_id=? and revoked_at is null",
			Long.class, owner.id());
		long linkId = links.isEmpty() ? insert(
			"insert into platform_link (member_id,platform_worker_id,consent_version,consented_at) values (?,?,'farm-platform-v1','2026-11-01 00:00:00')",
			owner.id(), worker) : links.getFirst();
		var contracts = jdbc.queryForList(
			"select id from insurance_contract where member_id=? and product_version_id=? order by id", Long.class,
			owner.id(), versionId);
		long contractId = contracts.isEmpty() ? insert(
			"insert into insurance_contract (member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-11-01 00:00:00','2026-11-01 00:00:00','2027-02-01 00:00:00','ACTIVE')",
			owner.id(), versionId) : contracts.getFirst();
		ObjectNode work = json.createObjectNode()
			.put("assignmentId", assignment)
			.put("workerId", worker)
			.put("confirmedAt", "2026-11-20T09:00:00+09:00")
			.put("agreedWorkDate", "2026-11-25")
			.put("agreedTimeZone", "GMT+9")
			.put("agreedWorkLocation", "약정 당시 농장")
			.put("agreedCropCode", "CABBAGE")
			.put("agreedWorkTypeCode", "HARVEST")
			.put("agreedWorkGroupId", "OPEN_FIELD_HARVEST")
			.put("agreedStartAt", "2026-11-25T08:00:00+09:00")
			.put("agreedEndAt", "2026-11-25T17:00:00+09:00")
			.put("agreedDailyWage", 120000)
			.put("agreedLatitude", 37.123456)
			.put("agreedLongitude", 127.654321);
		work.putNull("agreedBreakStartAt").putNull("agreedBreakEndAt");
		String snapshot = json.writeValueAsString(work);
		long eventId = insert("""
			insert into platform_work_event (platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,reason_detail,occurred_at,source_updated_at,received_at,intake_next_attempt_at,source_payload,work_snapshot)
			values (?,?,'1',?,'CANCELLED','WEATHER','기상 사유 취소','2026-11-24 00:00:00','2026-11-24 00:00:00','2026-11-28 03:00:00','2026-11-28 03:00:00','{"weatherReasonCode":"RAIN"}',?)
			""", linkId, assignment + 100000L, assignment, snapshot);
		var saved = claims.saveAndFlush(
			new ClaimCase(contractId, assignment, eventId, snapshot, LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)));
		if (!status.equals("REVIEWING"))
			jdbc.update("update claim_case set status=? where id=?", status, saved.getId());
		history.saveAndFlush(new ClaimHistory(saved.getId(), LocalDateTime.ofInstant(NOW, ZoneOffset.UTC)));
		return new Fixture(saved.getId(), contractId, eventId, linkId, snapshot);
	}

	@Test
	@DisplayName("직원이 최종 승인하면 커밋 후 지급을 시작하고 청구까지 완료한다")
	void finalApprovalStartsPayoutAfterCommit() throws Exception {
		Fixture fixture = claim(one, "REVIEWING");

		long assessmentId = assessment(fixture, 1, "R1", "80", "CALCULATED");

		long bandId = band("R1", 0, 100, 99_610L);

		connectPayoutAccount(one.id());

		String transactionRef = UUID.randomUUID().toString();

		stubSuccessfulPayout(fixture, transactionRef);

		String body = approvalBody(fixture, assessmentId, bandId, 99_610L);

		mvc.perform(post(ROOT + "/" + fixture.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control", "no-store"));

		Map<String, Object> payout = jdbc.queryForMap("""
			select status, amount, transaction_ref, paid_at
			from insurance_payout
			where claim_case_id = ?
			""", fixture.id());

		assertThat(payout.get("status")).isEqualTo("PAID");
		assertThat(((Number)payout.get("amount")).longValue()).isEqualTo(99_610L);
		assertThat(payout.get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(payout.get("paid_at")).isNotNull();

		assertThat(jdbc.queryForObject("""
			select status
			from claim_case
			where id = ?
			""", String.class, fixture.id())).isEqualTo("PAID");

		assertThat(jdbc.queryForObject("""
			select count(*)
			from claim_history
			where claim_case_id = ?
			  and action = 'PAYMENT_COMPLETED'
			""", Long.class, fixture.id())).isEqualTo(1L);

		mvc.perform(post(ROOT + "/" + fixture.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body)).andExpect(status().isConflict());

		verify(wonbankHttp).post(eq(PAYOUT_PATH), anyString());

		verify(wonbankHttp, never()).get(anyString());
	}

	@Test
	@DisplayName("지급 응답이 불명확해도 승인은 유지하고 같은 지급 건으로 복구한다")
	void preservesApprovalAndRecoversUnknownPayment() throws Exception {
		Fixture fixture = claim(one, "REVIEWING");

		long assessmentId = assessment(fixture, 1, "R1", "80", "CALCULATED");

		long bandId = band("R1", 0, 100, 99_610L);

		connectPayoutAccount(one.id());

		when(wonbankHttp.post(eq(PAYOUT_PATH), anyString())).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		when(wonbankHttp.get(anyString())).thenReturn(new WonbankHttpResponse(404, """
			{"code":"TRANSACTION_NOT_FOUND"}
			"""));

		mvc.perform(post(ROOT + "/" + fixture.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.content(approvalBody(fixture, assessmentId, bandId, 99_610L))).andExpect(status().isNoContent());

		Map<String, Object> before = jdbc.queryForMap("""
			select id, status, grant_ref, requested_at
			from insurance_payout
			where claim_case_id = ?
			""", fixture.id());

		assertThat(before.get("status")).isEqualTo("CONFIRMING");

		assertThat(jdbc.queryForObject("""
			select status
			from claim_case
			where id = ?
			""", String.class, fixture.id())).isEqualTo("APPROVED");

		String transactionRef = UUID.randomUUID().toString();

		// doAnswer를 사용하므로 앞서 설정한 예외를 발생시키지 않고 교체한다.
		stubSuccessfulPayout(fixture, transactionRef);

		when(clock.instant()).thenReturn(NOW.plusSeconds(31));

		InsurancePayoutExecutionResult result = payoutExecutions.executeApproved(fixture.id());

		assertThat(result.status()).isEqualTo(InsurancePayoutExecutionResult.Status.PAID);

		Map<String, Object> after = jdbc.queryForMap("""
			select id, status, grant_ref, requested_at, transaction_ref
			from insurance_payout
			where claim_case_id = ?
			""", fixture.id());

		assertThat(after.get("id")).isEqualTo(before.get("id"));
		assertThat(after.get("grant_ref")).isEqualTo(before.get("grant_ref"));
		assertThat(after.get("requested_at")).isEqualTo(before.get("requested_at"));

		assertThat(after.get("status")).isEqualTo("PAID");
		assertThat(after.get("transaction_ref")).isEqualTo(transactionRef);

		verify(wonbankHttp, times(2)).post(eq(PAYOUT_PATH), anyString());
	}

	private Account account(String name, boolean admin) throws Exception {
		String login = "admin-claim-" + UUID.randomUUID();

		long id = number(mvc.perform(post("/api/auth/signup").with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(json.writeValueAsString(Map.of("loginId", login, "name", name, "password", PASSWORD))))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(), "$.id");

		if (admin) {
			jdbc.update("update member set role='ADMIN' where id=?", id);
		}

		MockHttpSession session = (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content(jsonCredentials(login, PASSWORD)))
			.andExpect(status().isNoContent())
			.andReturn()
			.getRequest()
			.getSession(false);

		return new Account(id, session);
	}

	@Test
	@DisplayName("지원하지 않는 응답 형식은 승인과 지급 실행 전에 거절한다")
	void rejectsUnsupportedAcceptBeforeApproval() throws Exception {
		Fixture fixture = claim(one, "REVIEWING");

		long assessmentId = assessment(fixture, 1, "R1", "80", "CALCULATED");

		long bandId = band("R1", 0, 100, 99_610L);

		mvc.perform(post(ROOT + "/" + fixture.id() + "/approve").session(admin.session())
			.with(csrf())
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_XML)
			.content(approvalBody(fixture, assessmentId, bandId, 99_610L))).andExpect(status().isNotAcceptable());

		assertThat(jdbc.queryForObject("""
			select status
			from claim_case
			where id = ?
			""", String.class, fixture.id())).isEqualTo("REVIEWING");

		assertThat(jdbc.queryForObject("""
			select count(*)
			from claim_approval
			where claim_case_id = ?
			""", Long.class, fixture.id())).isZero();

		assertThat(jdbc.queryForObject("""
			select count(*)
			from insurance_payout
			where claim_case_id = ?
			""", Long.class, fixture.id())).isZero();

		verifyNoInteractions(wonbankHttp);
	}

	@ParameterizedTest
	@ValueSource(strings = {"READY", "CONFIRMING", "PAID"})
	@DisplayName("회원 본인과 관리자는 지급 상태를 조회할 수 있다")
	void ownerAndAdminCanReadPayout(String payoutStatus) throws Exception {
		Fixture fixture = claim(one, "PAID".equals(payoutStatus) ? "PAID" : "APPROVED");

		long payoutId = createPayoutForQuery(fixture, payoutStatus);

		for (String path : List.of("/api/claims/" + fixture.id() + "/payout", ROOT + "/" + fixture.id() + "/payout")) {
			MockHttpSession session = path.startsWith("/api/admin/") ? admin.session() : one.session();

			mvc.perform(get(path).session(session).accept(MediaType.APPLICATION_JSON))
				.andExpect(status().isOk())
				.andExpect(header().string("Cache-Control", "no-store"))
				.andExpect(jsonPath("$.payoutId").value(payoutId))
				.andExpect(jsonPath("$.claimCaseId").value(fixture.id()))
				.andExpect(jsonPath("$.amount").value(99_610))
				.andExpect(jsonPath("$.currency").value("KRW"))
				.andExpect(jsonPath("$.status").value(payoutStatus))
				.andExpect(jsonPath("$.grantRef").doesNotExist())
				.andExpect(jsonPath("$.externalMemberId").doesNotExist());
		}

		verifyNoInteractions(wonbankHttp);
	}

	@Test
	@DisplayName("타인 청구와 존재하지 않는 청구는 같은 404 오류를 반환한다")
	void hidesOtherMembersPayout() throws Exception {
		Fixture fixture = claim(one, "APPROVED");

		createPayoutForQuery(fixture, "READY");

		String otherMemberResponse = mvc.perform(
				get("/api/claims/" + fixture.id() + "/payout").session(two.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isNotFound())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("PAYOUT_NOT_FOUND"))
			.andReturn()
			.getResponse()
			.getContentAsString();

		String missingResponse = mvc.perform(
				get("/api/claims/" + Long.MAX_VALUE + "/payout").session(two.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("PAYOUT_NOT_FOUND"))
			.andReturn()
			.getResponse()
			.getContentAsString();

		assertThat(json.readTree(otherMemberResponse)).isEqualTo(json.readTree(missingResponse));

		verifyNoInteractions(wonbankHttp);
	}

	@Test
	@DisplayName("본인 청구라도 지급 건이 아직 없으면 404를 반환한다")
	void returnsNotFoundBeforePayoutCreation() throws Exception {
		Fixture fixture = claim(one, "REVIEWING");

		mvc.perform(
				get("/api/claims/" + fixture.id() + "/payout").session(one.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isNotFound())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("PAYOUT_NOT_FOUND"));

		verifyNoInteractions(wonbankHttp);
	}

	@Test
	@DisplayName("근로자 회원은 관리자 지급 조회 경로를 호출할 수 없다")
	void workerCannotUseAdminPayoutQuery() throws Exception {
		Fixture fixture = claim(one, "APPROVED");

		createPayoutForQuery(fixture, "READY");

		mvc.perform(
				get(ROOT + "/" + fixture.id() + "/payout").session(one.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isForbidden());

		verifyNoInteractions(wonbankHttp);
	}

	@Test
	@DisplayName("비로그인 지급 조회는 401을 반환한다")
	void anonymousCannotReadPayout() throws Exception {
		Fixture fixture = claim(one, "APPROVED");

		createPayoutForQuery(fixture, "READY");

		for (String path : List.of("/api/claims/" + fixture.id() + "/payout", ROOT + "/" + fixture.id() + "/payout")) {
			mvc.perform(get(path).accept(MediaType.APPLICATION_JSON)).andExpect(status().isUnauthorized());
		}

		verifyNoInteractions(wonbankHttp);
	}

	@Test
	@DisplayName("지급 시각은 GMT+9로 반환하고 조회로 상태·버전·이력을 변경하지 않는다")
	void returnsGmt9WithoutChangingPayment() throws Exception {
		Fixture fixture = claim(one, "PAID");

		long payoutId = createPayoutForQuery(fixture, "PAID");

		Map<String, Object> payoutBefore = jdbc.queryForMap("""
			select *
			from insurance_payout
			where id = ?
			""", payoutId);

		Map<String, Object> claimBefore = jdbc.queryForMap("""
			select status, updated_at
			from claim_case
			where id = ?
			""", fixture.id());

		Long historyBefore = jdbc.queryForObject("""
			select count(*)
			from claim_history
			where claim_case_id = ?
			""", Long.class, fixture.id());

		String requestedAt = NOW.minusSeconds(2).atOffset(ZoneOffset.ofHours(9)).toString();

		String paidAt = NOW.minusSeconds(1).atOffset(ZoneOffset.ofHours(9)).toString();

		mvc.perform(
				get("/api/claims/" + fixture.id() + "/payout").session(one.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.requestedAt").value(requestedAt))
			.andExpect(jsonPath("$.paidAt").value(paidAt));

		assertThat(jdbc.queryForMap("""
			select *
			from insurance_payout
			where id = ?
			""", payoutId)).isEqualTo(payoutBefore);

		assertThat(jdbc.queryForMap("""
			select status, updated_at
			from claim_case
			where id = ?
			""", fixture.id())).isEqualTo(claimBefore);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from claim_history
			where claim_case_id = ?
			""", Long.class, fixture.id())).isEqualTo(historyBefore);

		verifyNoInteractions(wonbankHttp);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "+1", "01", "0x10", "9223372036854775808"})
	@DisplayName("잘못된 형식과 범위의 청구 ID는 400으로 거절한다")
	void rejectsInvalidPayoutClaimId(String rawClaimId) throws Exception {
		mvc.perform(
				get("/api/claims/{claimId}/payout", rawClaimId).session(one.session()).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isBadRequest())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_CLAIM_ID"));

		verifyNoInteractions(wonbankHttp);
	}

	private long insert(String sql, Object... values) {
		var key = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
			for (int n = 0; n < values.length; n++)
				statement.setObject(n + 1, values[n]);
			return statement;
		}, key);
		return key.getKey().longValue();
	}

	private void connectPayoutAccount(long memberId) {
		LocalDateTime linkedAt = LocalDateTime.ofInstant(NOW.minusSeconds(60), ZoneOffset.UTC);

		long memberLinkId = insert("""
			insert into wonbank_member_link (
			    member_id, wonbank_link_id, wonbank_customer_ref,
			    linked_at, last_verified_at
			) values (?, ?, ?, ?, ?)
			""", memberId, memberId, UUID.randomUUID().toString(), linkedAt, linkedAt);

		jdbc.update("""
			insert into wonbank_account_link (
			    member_id, member_link_id, purpose,
			    account_ref, grant_ref, consent_version,
			    linked_at, verified_at, version
			) values (
			    ?, ?, 'PAYOUT_RECEIVE',
			    ?, ?, 'v1', ?, ?, 0
			)
			""", memberId, memberLinkId, PAYOUT_ACCOUNT, PAYOUT_GRANT, linkedAt, linkedAt);
	}

	private void stubSuccessfulPayout(Fixture fixture, String transactionRef) {
		doAnswer(invocation -> {
			// HTTP 호출 시점에 승인 트랜잭션이 끝났는지 검증한다.
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

			// 현재 트랜잭션이 없으므로 JDBC는 별도 연결로
			// 이미 커밋된 승인과 지급 준비 데이터를 조회한다.
			assertThat(jdbc.queryForObject("""
				select count(*)
				from claim_approval
				where claim_case_id = ?
				""", Long.class, fixture.id())).isEqualTo(1L);

			Map<String, Object> payout = jdbc.queryForMap("""
				select id, status, external_member_id,
				       destination_account_ref, grant_ref, amount
				from insurance_payout
				where claim_case_id = ?
				""", fixture.id());

			assertThat(payout.get("status")).isEqualTo("CONFIRMING");
			assertThat(payout.get("destination_account_ref")).isEqualTo(PAYOUT_ACCOUNT);
			assertThat(payout.get("grant_ref")).isEqualTo(PAYOUT_GRANT);

			assertThat(jdbc.queryForObject("""
				select status
				from claim_case
				where id = ?
				""", String.class, fixture.id())).isEqualTo("APPROVED");

			String requestBody = invocation.getArgument(1, String.class);
			JsonNode request = json.readTree(requestBody);

			long payoutId = ((Number)payout.get("id")).longValue();
			long amount = ((Number)payout.get("amount")).longValue();

			assertThat(request.get("payoutId").longValue()).isEqualTo(payoutId);
			assertThat(request.get("externalMemberId").asString()).isEqualTo(Long.toString(one.id()));
			assertThat(request.get("grantRef").asString()).isEqualTo(PAYOUT_GRANT);
			assertThat(request.get("amount").longValue()).isEqualTo(amount);

			ObjectNode response = json.createObjectNode();

			response.put("payoutId", payoutId);
			response.put("transactionRef", transactionRef);
			response.put("insurerAccountRef", PAYOUT_INSURER);
			response.put("destinationAccountRef", PAYOUT_ACCOUNT);
			response.put("amount", amount);
			response.put("currency", "KRW");
			response.put("completedAt", NOW.atOffset(ZoneOffset.ofHours(9)).toString());

			return new WonbankHttpResponse(200, json.writeValueAsString(response));
		}).when(wonbankHttp).post(eq(PAYOUT_PATH), anyString());
	}

	private long createPayoutForQuery(Fixture fixture, String payoutStatus) throws Exception {
		long assessmentId = assessment(fixture, 1, "R1", "80", "CALCULATED");

		long payoutId = insert("""
			insert into insurance_payout (
			    claim_case_id, approved_assessment_id,
			    amount, status
			) values (?, ?, 99610, 'READY')
			""", fixture.id(), assessmentId);

		if ("CONFIRMING".equals(payoutStatus) || "PAID".equals(payoutStatus)) {

			jdbc.update("""
					update insurance_payout
					set status = 'CONFIRMING',
					    external_member_id = ?,
					    destination_account_ref = ?,
					    grant_ref = ?,
					    requested_at = ?
					where id = ?
					""", Long.toString(one.id()), PAYOUT_ACCOUNT, PAYOUT_GRANT,
				LocalDateTime.ofInstant(NOW.minusSeconds(2), ZoneOffset.UTC), payoutId);
		}

		if ("PAID".equals(payoutStatus)) {
			jdbc.update("""
					update insurance_payout
					set status = 'PAID',
					    transaction_ref = ?,
					    insurer_account_ref = ?,
					    paid_at = ?
					where id = ?
					""", UUID.randomUUID().toString(), PAYOUT_INSURER,
				LocalDateTime.ofInstant(NOW.minusSeconds(1), ZoneOffset.UTC), payoutId);
		}

		return payoutId;
	}

	private static long number(String json, String path) {
		return ((Number)JsonPath.read(json, path)).longValue();
	}

	private record Account(long id, MockHttpSession session) {
	}

	private record Fixture(long id, long contractId, long eventId, long linkId, String snapshot) {
	}
}
