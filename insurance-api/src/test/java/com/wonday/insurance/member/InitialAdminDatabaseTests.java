package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = {
	"spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_init_admin_${random.uuid}?createDatabaseIfNotExist=true",
	"insurance.admin-bootstrap.login-id=initial-startup-operator",
	"insurance.admin-bootstrap.password=Initial-test-password",
	"insurance.admin-bootstrap.name=초기 관리자"})
@AutoConfigureMockMvc
class InitialAdminDatabaseTests {

	@Autowired InitialAdminAccountService service;
	@Autowired InitialAdminProperties properties;
	@MockitoSpyBean MemberLoginIdPolicy loginIds;
	@Autowired MemberRepository members;
	@Autowired PasswordEncoder passwords;
	@Autowired JdbcTemplate jdbc;
	@Autowired MockMvc mvc;

	@BeforeEach void verifyTestDatabase() {
		assertThat(jdbc.queryForObject("select database()", String.class)).matches("insurance_test_init_admin_[0-9a-fA-F-]{36}");
	}

	@Test void applicationStartupCreatesBcryptAdminThatCanAuthenticateAndReadActualCustomers() throws Exception {
		var account = members.findByLoginId(properties.loginId()).orElseThrow();
		assertThat(account.getRole()).isEqualTo(MemberRole.ADMIN);
		assertThat(account.getPasswordHash()).startsWith("$2").isNotEqualTo(properties.password());
		assertThat(passwords.matches(properties.password(), account.getPasswordHash())).isTrue();
		var result = mvc.perform(post("/api/auth/admin-login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content("{\"loginId\":\"initial-startup-operator\",\"password\":\"Initial-test-password\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(account.getId())).andExpect(jsonPath("$.role").value("ADMIN")).andReturn();
		var session = (MockHttpSession) result.getRequest().getSession(false);
		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		mvc.perform(get("/api/admin/customers").session(session)).andExpect(status().isOk());
	}

	@Test void restartOrChangedBootstrapPasswordNeverReplacesExistingAdmin() {
		var before = members.findByLoginId(properties.loginId()).orElseThrow();
		service.initialize(properties);
		service.initialize(new InitialAdminProperties(properties.loginId(), "Different-test-password", "바뀐 설정 이름"));
		var after = members.findByLoginId(properties.loginId()).orElseThrow();
		assertThat(after.getId()).isEqualTo(before.getId()); assertThat(after.getPasswordHash()).isEqualTo(before.getPasswordHash());
		assertThat(after.getName()).isEqualTo(before.getName()); assertThat(after.getRole()).isEqualTo(MemberRole.ADMIN);
		assertThat(passwords.matches("Different-test-password", after.getPasswordHash())).isFalse();
	}

	@Test void workerAndDemoCollisionsNeverChangeExistingAccountOrCreateAnotherAccount() {
		for (MemberRole role : new MemberRole[]{MemberRole.WORKER, MemberRole.DEMO_ADMIN}) {
			String login = "existing-" + UUID.randomUUID();
			var existing = members.saveAndFlush(new Member(login, "original-hash", "원래 회원", role));
			long count = members.count();
			assertThatThrownBy(() -> service.initialize(settings(login))).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("existing account was preserved");
			var after = members.findById(existing.getId()).orElseThrow();
			assertThat(after.getRole()).isEqualTo(role); assertThat(after.getPasswordHash()).isEqualTo("original-hash");
			assertThat(after.getName()).isEqualTo("원래 회원"); assertThat(members.count()).isEqualTo(count);
		}
	}

	@Test void caseInsensitiveUniqueCollisionAlsoPreservesTheWorker() {
		String login = "collision-" + UUID.randomUUID();
		var worker = members.saveAndFlush(new Member(login, "original-hash", "기존 회원", MemberRole.WORKER));
		assertThatThrownBy(() -> service.initialize(settings(login.toUpperCase(java.util.Locale.ROOT)))).isInstanceOf(IllegalStateException.class);
		assertThat(members.findById(worker.getId()).orElseThrow().getRole()).isEqualTo(MemberRole.WORKER);
		assertThat(members.findById(worker.getId()).orElseThrow().getPasswordHash()).isEqualTo("original-hash");
	}

	@Test void reservedSystemIdentitiesAndInvalidSettingsDoNotCreateAnAdmin() {
		long before = members.count();
		for (String login : java.util.List.of("__wonday_demo_admin__", "__WÓNDAY_DEMO_ADMIN__", "__weather_collection_batch__")) {
			assertThatThrownBy(() -> service.initialize(settings(login))).isInstanceOf(IllegalStateException.class).hasMessageContaining("reserved");
		}
		for (var settings : InitialAdminAccountServiceTests.invalidSettings()) {
			assertThatThrownBy(() -> service.initialize(settings)).isInstanceOf(IllegalStateException.class);
		}
		assertThat(members.count()).isEqualTo(before);
	}

	@Test void concurrentStartupCreatesOneAccountAndLaterStartupPreservesIt() throws Exception {
		String login = "parallel-" + UUID.randomUUID(); var configuration = settings(login);
		var snapshots = new CountDownLatch(2);
		doAnswer(invocation -> {
			boolean reserved = (boolean) invocation.callRealMethod();
			// 두 트랜잭션이 INSERT 전에 같은 과거 읽기 스냅샷을 갖도록 보장한다.
			jdbc.queryForObject("select count(*) from member", Long.class);
			snapshots.countDown();
			if (!snapshots.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent snapshots did not overlap");
			return reserved;
		}).when(loginIds).reserved(login);
		var ready = new CountDownLatch(2); var start = new CountDownLatch(1);
		try (var pool = Executors.newFixedThreadPool(2)) {
			var one = pool.submit(() -> {ready.countDown(); start.await(); service.initialize(configuration); return true;});
			var two = pool.submit(() -> {ready.countDown(); start.await(); service.initialize(configuration); return true;});
			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue(); start.countDown();
			assertThat(one.get(20, TimeUnit.SECONDS)).isTrue(); assertThat(two.get(20, TimeUnit.SECONDS)).isTrue();
		}
		assertThat(jdbc.queryForObject("select count(*) from member where login_id=?", Long.class, login)).isEqualTo(1);
		var account = members.findByLoginId(login).orElseThrow();
		assertThat(account.getRole()).isEqualTo(MemberRole.ADMIN); assertThat(passwords.matches(configuration.password(), account.getPasswordHash())).isTrue();
		service.initialize(configuration);
		assertThat(members.findByLoginId(login).orElseThrow().getPasswordHash()).isEqualTo(account.getPasswordHash());
	}

	private static InitialAdminProperties settings(String login) { return new InitialAdminProperties(login, "Initial-test-password", "관리자"); }
}
