package com.wonday.insurance.member;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_pub_admin_${random.uuid}?createDatabaseIfNotExist=true",
	"insurance.admin-public.enabled=true", "insurance.admin-demo.enabled=false"})
@AutoConfigureMockMvc
class PublicAdminSessionTests {

	static final String PATH = "/api/auth/admin-demo-session";
	@Autowired MockMvc mvc;
	@Autowired PublicAdminAccountService accounts;
	@Autowired MemberRepository members;
	@Autowired MemberService registration;
	@Autowired MemberAccessService access;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder encoder;
	@MockitoSpyBean PublicAdminProperties mode;

	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()", String.class)).matches("insurance_test_pub_admin_[0-9a-fA-F-]{36}");
		members.findByLoginId(PublicAdminAccountService.LOGIN_ID).ifPresent(members::delete);
	}

	@Test void availabilityAndMissingCsrfDoNotCreateAccounts() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.publicAdmin").value(true))
			.andExpect(header().string("Cache-Control", "no-store"));
		mvc.perform(post(PATH)).andExpect(status().isForbidden());
		assertThat(members.findByLoginId(PublicAdminAccountService.LOGIN_ID)).isEmpty();
	}

	@Test void anonymousVisitorAutomaticallyGetsRealAdminAndCanReadUninsuredCustomerAndReachWrites() throws Exception {
		var worker = members.saveAndFlush(new Member("worker-" + UUID.randomUUID(), "worker-hash", "신규 미가입 회원", MemberRole.WORKER));
		var anonymous = new MockHttpSession(); anonymous.setNew(false); String oldId = anonymous.getId();
		var result = mvc.perform(post(PATH).session(anonymous).with(csrf()).with(request -> {
			request.setRequestedSessionId(oldId); request.setRequestedSessionIdValid(true); return request;
		}).contentType(MediaType.APPLICATION_JSON).content("{\"memberId\":999,\"role\":\"WORKER\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist()).andReturn();
		var session = (MockHttpSession) result.getRequest().getSession(false);
		assertThat(session.getId()).isNotEqualTo(oldId);
		var context = (SecurityContext) session.getAttribute("SPRING_SECURITY_CONTEXT");
		assertThat(((MemberPrincipal) context.getAuthentication().getPrincipal()).getPassword()).isNull();
		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		mvc.perform(get("/api/admin/customers").session(session).param("memberId", worker.getId().toString()))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(worker.getId()));
		mvc.perform(post("/api/admin/weather/collections").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"stationCode\":\"invalid\",\"date\":\"9999-01-01\"}"))
			.andExpect(status().isBadRequest()); // 관리자 검사 이후 입력 검증까지 도달, 외부 API 호출 없음.
	}

	@Test void workerSessionIsReplacedWithSharedAdminWithoutPromotingWorkerRecord() throws Exception {
		var worker = members.saveAndFlush(new Member("worker-" + UUID.randomUUID(), "original-password", "원래 근로자", MemberRole.WORKER));
		mvc.perform(post(PATH).with(csrf()).with(user(new MemberPrincipal(worker))))
			.andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		var unchanged = members.findById(worker.getId()).orElseThrow();
		assertThat(unchanged.getRole()).isEqualTo(MemberRole.WORKER); assertThat(unchanged.getPasswordHash()).isEqualTo("original-password");
	}

	@Test void simultaneousVisitorsReuseOneAccountAndNeverChangeItsMarker() throws Exception {
		var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> {start.await(); return accounts.principal().memberId();});
			var two = pool.submit(() -> {start.await(); return accounts.principal().memberId();}); start.countDown();
			assertThat(one.get(20, TimeUnit.SECONDS)).isEqualTo(two.get(20, TimeUnit.SECONDS));
		}
		var first = members.findByLoginId(PublicAdminAccountService.LOGIN_ID).orElseThrow();
		assertThat(accounts.principal().memberId()).isEqualTo(first.getId());
		assertThat(first.getPasswordHash()).isEqualTo(PublicAdminAccountService.DISABLED_PASSWORD);
		assertThat(jdbc.queryForObject("select count(*) from member where login_id=?", Long.class, PublicAdminAccountService.LOGIN_ID)).isEqualTo(1);
	}

	@Test void collidingExistingWorkerOrNormalAdminIsPreservedAndPublicSessionFails() throws Exception {
		for (MemberRole role : new MemberRole[]{MemberRole.WORKER, MemberRole.ADMIN}) {
			var existing = members.saveAndFlush(new Member(PublicAdminAccountService.LOGIN_ID, "existing-hash", "보존할 계정", role));
			mvc.perform(post(PATH).with(csrf())).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("ADMIN_DEMO_UNAVAILABLE"));
			var after = members.findById(existing.getId()).orElseThrow(); assertThat(after.getRole()).isEqualTo(role);
			assertThat(after.getPasswordHash()).isEqualTo("existing-hash"); assertThat(after.getName()).isEqualTo("보존할 계정"); members.delete(after);
		}
	}

	@Test void publicIdentityIsReservedByDatabaseCollationAndHasNoPasswordLogin() throws Exception {
		for (String id : java.util.List.of(PublicAdminAccountService.LOGIN_ID, "__WONDAY_PUBLIC_ADMIN__", " __wónday_public_admin__ ")) {
			assertThatThrownBy(() -> registration.register(id, "Worker", "test-password", NationalityType.DOMESTIC)).isInstanceOf(ResponseStatusException.class);
		}
		accounts.principal();
		mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(PublicAdminAccountService.LOGIN_ID, PublicAdminAccountService.DISABLED_PASSWORD)))
			.andExpect(status().isUnauthorized());
	}

	@Test void disablingPublicModeRevokesOldSessionsAndDirectAdminAccessButPreservesNormalAdmin() throws Exception {
		var result = mvc.perform(post(PATH).with(csrf())).andExpect(status().isOk()).andReturn();
		var session = (MockHttpSession) result.getRequest().getSession(false); long id = accounts.principal().memberId();
		doReturn(false).when(mode).enabled();
		mvc.perform(get("/api/admin/customers").session(session)).andExpect(status().isUnauthorized()); assertThat(session.isInvalid()).isTrue();
		assertThatThrownBy(() -> access.requireAdmin(id)).isInstanceOf(ResponseStatusException.class);
		mvc.perform(post(PATH).with(csrf())).andExpect(status().isNotFound());
		var real = members.saveAndFlush(new Member("real-" + UUID.randomUUID(), encoder.encode("test-password"), "일반 관리자", MemberRole.ADMIN));
		mvc.perform(get("/api/admin/customers").with(user(new MemberPrincipal(real)))).andExpect(status().isOk());
		access.requireAdmin(real.getId());
	}
}
