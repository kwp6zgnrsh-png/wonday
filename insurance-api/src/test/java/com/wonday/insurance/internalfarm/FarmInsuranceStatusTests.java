package com.wonday.insurance.internalfarm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.wonday.insurance.platform.FarmPlatformClient;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
	"insurance.internal.farm-service-token=status-test-token",
	"insurance.farm.service-token=opposite-direction-token"
})
@AutoConfigureMockMvc
@Transactional
class FarmInsuranceStatusTests {

	private static final String BASE = "/api/internal/farm/workers/";
	private static final Instant INSTANT = Instant.parse("2026-11-30T09:00:00.123456789Z");
	private static final LocalDateTime NOW = LocalDateTime.ofInstant(INSTANT, ZoneOffset.UTC).withNano(123456000);
	@Autowired MockMvc mvc;
	@Autowired EntityManager entities;
	@Autowired JdbcTemplate jdbc;
	@MockitoBean Clock clock;
	@MockitoBean FarmPlatformClient farm;
	private long versionId;

	@BeforeEach
	void prepare() throws Exception {
		when(clock.instant()).thenReturn(INSTANT);
		Object product = entity("product.InsuranceProduct");
		field(product, "productCode", UUID.randomUUID().toString()); field(product, "name", "가입 상태 테스트 상품");
		field(product, "description", "테스트"); field(product, "status", "CLOSED"); entities.persist(product);
		Object version = entity("product.ProductVersion");
		field(version, "product", product); field(version, "versionNo", 1);
		field(version, "salesStartAt", NOW.minusDays(10)); field(version, "salesEndAt", NOW.minusDays(5));
		field(version, "termsText", "테스트 약관"); field(version, "premiumTerms", "{}");
		field(version, "eligibleWorkGroups", "[]"); field(version, "stationSelectionRule", "{}");
		field(version, "windowRule", "{}"); field(version, "indexRules", "{}"); field(version, "payoutRules", "{}");
		entities.persist(version); versionId = id(version);
	}

	@Test
	void noLinkReturnsLinkRequiredRatherThanNotInsured() throws Exception {
		expect(31, "LINK_REQUIRED"); verifyNoInteractions(farm);
	}

	@Test
	void linkedMemberWithoutContractsReturnsNotInsuredWithoutWritesOrRemoteCalls() throws Exception {
		long member = member("WORKER"); link(member, 31, "old-consent-version", false);
		var before = snapshot(); expect(31, "NOT_INSURED"); assertThat(snapshot()).isEqualTo(before);
		verifyNoInteractions(farm);
	}

	@Test
	void activeCoverageIsInsuredEvenWhenProductSalesHaveEnded() throws Exception {
		long member = member("WORKER"); link(member, 31, "farm-platform-v1", false);
		contract(member, "ACTIVE", NOW.minusDays(1), NOW.plusDays(1));
		var before = snapshot(); expect(31, "INSURED"); assertThat(snapshot()).isEqualTo(before);
		verifyNoInteractions(farm);
	}

	@Test
	void futureCoverageIsInsuredAndConsentVersionsAreNotCompared() throws Exception {
		long member = member("WORKER"); link(member, 31, "older-than-current", false);
		contract(member, "ACTIVE", NOW.plusDays(1), NOW.plusDays(30)); expect(31, "INSURED");
	}

	@Test
	void coverageBeginningExactlyNowIsInsured() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW, NOW.plusDays(1)); expect(31, "INSURED");
	}

	@Test
	void endingExactlyNowIsExpiredEvenWhenStoredStatusIsActive() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW.minusDays(1), NOW); expect(31, "NOT_INSURED");
	}

	@Test
	void databaseMicrosecondPrecisionKeepsOneMicrosecondBeforeEndInsured() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW.minusDays(1), NOW.plusNanos(1000)); expect(31, "INSURED");
	}

	@ParameterizedTest
	@ValueSource(strings = {"CANCELLED", "TERMINATED", "EXPIRED", "REJECTED", "PENDING"})
	void invalidStoredStatusesDoNotCount(String status) throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, status, NOW.minusDays(1), NOW.plusDays(1)); expect(31, "NOT_INSURED");
	}

	@Test
	void pastContractsAndFutureAcceptedRecordsDoNotCount() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW.minusDays(4), NOW.minusDays(1));
		Object future = contract(member, "ACTIVE", NOW.plusDays(2), NOW.plusDays(3));
		field(future, "acceptedAt", NOW.plusDays(1)); expect(31, "NOT_INSURED");
	}

	@Test
	void anyOneValidContractIsEnough() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "EXPIRED", NOW.minusDays(4), NOW.minusDays(1));
		contract(member, "CANCELLED", NOW, NOW.plusDays(1));
		contract(member, "ACTIVE", NOW.plusDays(2), NOW.plusDays(3)); expect(31, "INSURED");
	}

	@Test
	void revokedOrUnverifiedLinksDoNotIdentifyAnInsuredMember() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", true);
		contract(member, "ACTIVE", NOW.minusDays(1), NOW.plusDays(1)); expect(31, "LINK_REQUIRED");
		long unverified = member("WORKER"); link(unverified, 32, "  ", false);
		contract(unverified, "ACTIVE", NOW.minusDays(1), NOW.plusDays(1)); expect(32, "LINK_REQUIRED");
	}

	@Test
	void linkedNonWorkerIsNotTreatedAsAWorker() throws Exception {
		long member = member("ADMIN"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW, NOW.plusDays(1)); expect(31, "LINK_REQUIRED");
	}

	@Test
	void otherMembersContractsAndClientMemberIdAreNotUsed() throws Exception {
		long own = member("WORKER"); link(own, 31, "v1", false);
		long other = member("WORKER"); link(other, 32, "v1", false);
		contract(other, "ACTIVE", NOW, NOW.plusDays(1));
		mvc.perform(authorized("31").param("memberId", String.valueOf(other))).andExpect(status().isOk())
			.andExpect(content().json("{\"status\":\"NOT_INSURED\"}"));
		expect(32, "INSURED");
	}

	@Test
	void timezoneDefaultsDoNotChangeCoverageComparison() throws Exception {
		long member = member("WORKER"); link(member, 31, "v1", false);
		contract(member, "ACTIVE", NOW.minusHours(1), NOW.plusHours(1));
		TimeZone original = TimeZone.getDefault();
		try { TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles")); expect(31, "INSURED"); }
		finally { TimeZone.setDefault(original); }
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "abc", "1.5", "01", "9223372036854775808"})
	void invalidWorkerIdHasFixed400Code(String value) throws Exception {
		mvc.perform(authorized(value)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_WORKER_ID"))
			.andExpect(header().string("Cache-Control", "no-store"));
	}

	@Test
	void largestPositiveLongIsAValidIdWithoutALink() throws Exception { expect(Long.MAX_VALUE, "LINK_REQUIRED"); }

	@ParameterizedTest
	@ValueSource(strings = {"", "Bearer wrong", "Bearer opposite-direction-token", "Basic status-test-token", "Bearer status-test-token ", "Bearer "})
	void missingWrongAndOppositeDirectionTokensCannotUseTheEndpoint(String header) throws Exception {
		mvc.perform(get(BASE + "31/insurance-status").header("Authorization", header))
			.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"))
			.andExpect(header().string("Cache-Control", "no-store"));
	}

	@Test
	void absentDuplicateAndOversizedHeadersAreRejected() throws Exception {
		for (var request : List.of(get(BASE + "31/insurance-status"),
			get(BASE + "31/insurance-status").header("Authorization", "Bearer status-test-token", "Bearer status-test-token"),
			get(BASE + "31/insurance-status").header("Authorization", "Bearer " + "x".repeat(8192)))) {
			mvc.perform(request).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));
		}
	}

	@Test
	void browserLoginOrServiceAuthorityCannotReplaceToken() throws Exception {
		mvc.perform(get(BASE + "31/insurance-status").with(user("worker").roles("WORKER"))).andExpect(status().isUnauthorized());
		mvc.perform(get(BASE + "31/insurance-status").with(user("admin").roles("ADMIN"))).andExpect(status().isUnauthorized());
	}

	@Test
	void validTokenNeedsNeitherSessionNorCsrfAndDoesNotCreateSession() throws Exception {
		var result = mvc.perform(get(BASE + "31/insurance-status").header("Authorization", "bearer status-test-token"))
			.andExpect(status().isOk()).andExpect(header().doesNotExist("Set-Cookie")).andReturn();
		assertThat(result.getRequest().getSession(false)).isNull();
		mvc.perform(get(BASE + "31/insurance-status")).andExpect(status().isUnauthorized());
	}

	@Test
	void tokenCannotAccessOtherRoutesOrMethods() throws Exception {
		mvc.perform(post(BASE + "31/insurance-status").header("Authorization", "Bearer status-test-token"))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("SERVICE_ACCESS_DENIED"));
		mvc.perform(get("/api/internal/farm/unknown").header("Authorization", "Bearer status-test-token")).andExpect(status().isForbidden());
		mvc.perform(get("/api/contracts").header("Authorization", "Bearer status-test-token")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/products")).andExpect(status().isOk());
	}

	private void expect(long workerId, String expected) throws Exception {
		entities.flush(); entities.clear();
		mvc.perform(authorized(String.valueOf(workerId))).andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(content().json("{\"status\":\"" + expected + "\"}"));
	}
	private MockHttpServletRequestBuilder authorized(String workerId) {
		return get(BASE + workerId + "/insurance-status").header("Authorization", "Bearer status-test-token");
	}
	private long member(String role) throws Exception {
		Object member = entity("member.Member");
		field(member, "loginId", "status-" + UUID.randomUUID()); field(member, "name", "가상 회원");
		field(member, "passwordHash", "unused-test-hash");
		field(member, "role", com.wonday.insurance.member.MemberRole.valueOf(role)); entities.persist(member); return id(member);
	}
	private void link(long memberId, long workerId, String version, boolean revoked) throws Exception {
		Object link = entity("platform.PlatformLink");
		field(link, "memberId", memberId); field(link, "workerId", workerId); field(link, "consentVersion", version);
		field(link, "consentedAt", NOW.minusDays(5)); if (revoked) field(link, "revokedAt", NOW.minusDays(1)); entities.persist(link);
	}
	private Object contract(long memberId, String status, LocalDateTime from, LocalDateTime to) throws Exception {
		Object contract = entity("contract.InsuranceContract");
		field(contract, "memberId", memberId); field(contract, "productVersionId", versionId); field(contract, "status", status);
		field(contract, "acceptedAt", NOW.minusDays(6)); field(contract, "coverageFrom", from); field(contract, "coverageTo", to);
		entities.persist(contract); return contract;
	}
	private Map<String, List<Map<String, Object>>> snapshot() {
		entities.flush(); entities.clear();
		Map<String, List<Map<String, Object>>> snapshot = new LinkedHashMap<>();
		for (String table : List.of("member", "platform_link", "insurance_contract")) snapshot.put(table, jdbc.queryForList("select * from " + table + " order by id"));
		return snapshot;
	}
	private static Object entity(String suffix) throws Exception {
		var constructor = Class.forName("com.wonday.insurance." + suffix).getDeclaredConstructor(); constructor.setAccessible(true); return constructor.newInstance();
	}
	private static void field(Object target, String name, Object value) { ReflectionTestUtils.setField(target, name, value); }
	private static long id(Object entity) { return (Long) ReflectionTestUtils.getField(entity, "id"); }
}
