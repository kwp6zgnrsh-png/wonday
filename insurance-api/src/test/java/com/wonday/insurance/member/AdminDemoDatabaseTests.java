package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
	"insurance.admin-demo.enabled=true",
	"insurance.admin-demo.allowed-origins=http://localhost:5174",
	// 환경변수의 개발 DB URL보다 우선해 매번 새 테스트 스키마를 강제한다.
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_admin_demo_${random.uuid}?createDatabaseIfNotExist=true"})
@AutoConfigureMockMvc
class AdminDemoDatabaseTests {
	@Autowired AdminDemoAccountService service;
	@Autowired MemberRepository members;
	@Autowired JdbcTemplate jdbc;
	@Autowired MockMvc mvc;
	@Autowired MemberService registration;
	@BeforeEach void clearReservedAccount() {
		assertThat(jdbc.queryForObject("select database()", String.class)).matches("insurance_test_admin_demo_[0-9a-fA-F-]{36}");
		members.findByLoginId(AdminDemoAccountService.LOGIN_ID).ifPresent(members::delete);
	}
	@Test void repeatedPreparationKeepsOneAdminWithDisabledPasswordLogin() {
		long first = service.principal().memberId(); assertThat(service.principal().memberId()).isEqualTo(first);
		var account = members.findById(first).orElseThrow();
		assertThat(account.getRole()).isEqualTo(MemberRole.DEMO_ADMIN); assertThat(account.getPasswordHash()).isEqualTo(AdminDemoAccountService.DISABLED_PASSWORD);
	}
	@Test void concurrentFirstPreparationUsesTheSamePersistedAccount() throws Exception {
		var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> { start.await(); return service.principal().memberId(); });
			var two = pool.submit(() -> { start.await(); return service.principal().memberId(); }); start.countDown();
			assertThat(one.get(15, TimeUnit.SECONDS)).isEqualTo(two.get(15, TimeUnit.SECONDS));
		}
	}
	@Test void reservedWorkerNameCollisionCannotChangeRoleOrPassword() {
		var worker = members.saveAndFlush(new Member(AdminDemoAccountService.LOGIN_ID, "worker-password-hash", "Original worker", MemberRole.WORKER));
		assertThatThrownBy(service::principal).isInstanceOf(IllegalStateException.class);
		var same = members.findById(worker.getId()).orElseThrow();
		assertThat(same.getRole()).isEqualTo(MemberRole.WORKER); assertThat(same.getPasswordHash()).isEqualTo("worker-password-hash"); assertThat(same.getName()).isEqualTo("Original worker");
	}
	@Test void realDemoAccountIsIsolatedWhileNormalAdminAndAnonymousKeepTheirBoundaries() throws Exception {
		var result = mvc.perform(post("/api/auth/admin-demo-session").with(csrf()).header("Origin", "http://localhost:5174"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.role").value("DEMO_ADMIN")).andReturn();
		var session = (MockHttpSession) result.getRequest().getSession(false);
		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("DEMO_ADMIN"));
		mvc.perform(get("/api/admin/dashboard").session(session)).andExpect(status().isForbidden());
		mvc.perform(post("/api/admin/weather/collections").session(session).with(csrf()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"stationCode\":\"477802A001\",\"date\":\"9999-01-01\"}")).andExpect(status().isForbidden());
		mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
		var admin = members.saveAndFlush(new Member("real-admin-"+java.util.UUID.randomUUID(), "admin-password", "Real admin", MemberRole.ADMIN));
		var principal = new MemberPrincipal(admin);
		mvc.perform(get("/api/admin/dashboard").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(principal))).andExpect(status().isOk());
		mvc.perform(post("/api/admin/weather/collections").with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(principal)).with(csrf()).contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"stationCode\":\"477802A001\",\"date\":\"9999-01-01\"}")).andExpect(status().isBadRequest());
	}
	@Test void registrationReservesIdsUsingActualUniqueColumnCollationBeforeAnyDemoAccountExists() {
		for (String loginId : java.util.List.of(AdminDemoAccountService.LOGIN_ID, "__WONDAY_DEMO_ADMIN__", " __wonday_demo_admin__ ", "__wónday_demo_admin__", "__weather_collection_batch__")) {
			assertThatThrownBy(() -> registration.register(loginId, "Worker", "safe-test-password", NationalityType.DOMESTIC)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
			assertThat(members.findByLoginId(AdminDemoAccountService.LOGIN_ID)).isEmpty();
		}
		assertThat(service.principal().role()).isEqualTo(MemberRole.DEMO_ADMIN);
		assertThat(registration.register("worker-"+java.util.UUID.randomUUID(), "Worker", "safe-test-password", NationalityType.DOMESTIC).getRole()).isEqualTo(MemberRole.WORKER);
	}
}
