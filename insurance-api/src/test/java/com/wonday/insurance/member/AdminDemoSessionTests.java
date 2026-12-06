package com.wonday.insurance.member;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import com.wonday.insurance.activity.OperatorFailureWriter;
import com.wonday.insurance.config.SecurityConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AdminDemoSessionApi.class, MemberAuthApi.class, LoginApi.class}, properties = {
	"spring.datasource.url=", "insurance.admin-demo.enabled=true", "insurance.admin-demo.allowed-origins=http://localhost:5174"})
@Import({SecurityConfig.class, MemberService.class})
class AdminDemoSessionTests {
	static final String PATH = "/api/auth/admin-demo-session", ORIGIN = "http://localhost:5174";
	@Autowired MockMvc mvc;
	@Autowired PasswordEncoder encoder;
	@MockitoBean OperatorFailureWriter operationalLogs;
	@MockitoBean MemberService members;
	@MockitoBean AdminDemoAccountService accounts;
	@MockitoBean PublicAdminAccountService publicAccounts;
	@MockitoBean MemberSignupService signupService;
	Member demo;

	@BeforeEach void setup() {
		demo = member(50, AdminDemoAccountService.DISABLED_PASSWORD, MemberRole.DEMO_ADMIN);
		when(accounts.principal()).thenReturn(new MemberPrincipal(demo)); when(members.current(50)).thenReturn(demo);
	}

	@Test void availabilityIsUncachedAndDoesNotAuthenticateOrProvision() throws Exception {
		mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true)).andExpect(header().string("Cache-Control", "no-store"));
		mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized()); verifyNoInteractions(accounts);
	}

	@Test void automaticSessionUsesSpringSecurityAndRotatesSessionAndCsrf() throws Exception {
		var anonymous = new MockHttpSession(); String oldId = anonymous.getId(), token = csrfToken(anonymous);
		anonymous.setNew(false);
		var result = mvc.perform(post(PATH).session(anonymous).with(request -> { request.setRequestedSessionId(oldId); request.setRequestedSessionIdValid(true); return request; }).header("Origin", ORIGIN).header("X-CSRF-TOKEN", token)
			.contentType(MediaType.APPLICATION_JSON).content("{\"memberId\":999,\"role\":\"ADMIN\"}"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(50)).andExpect(jsonPath("$.role").value("DEMO_ADMIN"))
			.andExpect(jsonPath("$.passwordHash").doesNotExist()).andExpect(header().string("Cache-Control", "no-store")).andReturn();
		var session = (MockHttpSession) result.getRequest().getSession(false); assertThat(session.getId()).isNotEqualTo(oldId);
		var context = (SecurityContext) session.getAttribute("SPRING_SECURITY_CONTEXT");
		assertThat(((MemberPrincipal) context.getAuthentication().getPrincipal()).memberId()).isEqualTo(50);
		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(50));
		mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", token)).andExpect(status().isForbidden());
		mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", csrfToken(session))).andExpect(status().isNoContent());
		assertThat(session.isInvalid()).isTrue(); verify(accounts, times(1)).principal();
	}

	@Test void csrfAndExactAdminOriginAreRequiredBeforeAccountCreation() throws Exception {
		mvc.perform(post(PATH).header("Origin", ORIGIN)).andExpect(status().isForbidden());
		for (String origin : new String[]{"https://attacker.example", ORIGIN + ".attacker.example", "null", ORIGIN + "/"}) {
			mvc.perform(post(PATH).with(csrf()).header("Origin", origin)).andExpect(status().isForbidden());
		}
		mvc.perform(post(PATH).with(csrf())).andExpect(status().isForbidden()); verifyNoInteractions(accounts);
	}

	@Test void existingWorkerOrRevokedAdminIsNeverPromoted() throws Exception {
		var worker = member(7, encoder.encode("worker-password"), MemberRole.WORKER); when(members.current(7)).thenReturn(worker);
		mvc.perform(post(PATH).with(csrf()).with(user(new MemberPrincipal(worker))).header("Origin", ORIGIN))
			.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ADMIN_DEMO_SESSION_CONFLICT"));
		var staleAdmin = member(7, worker.getPasswordHash(), MemberRole.ADMIN);
		mvc.perform(post(PATH).with(csrf()).with(user(new MemberPrincipal(staleAdmin))).header("Origin", ORIGIN)).andExpect(status().isForbidden());
		verifyNoInteractions(accounts); assertThat(worker.getRole()).isEqualTo(MemberRole.WORKER);
	}

	@Test void existingAdminIsPreservedWithoutCreatingAnotherAccount() throws Exception {
		var admin = member(77, "existing-admin-password", MemberRole.ADMIN); when(members.current(77)).thenReturn(admin);
		mvc.perform(post(PATH).with(csrf()).with(user(new MemberPrincipal(admin))).header("Origin", ORIGIN))
			.andExpect(status().isOk()).andExpect(jsonPath("$.id").value(77)); verifyNoInteractions(accounts);
	}

	@Test void demoSessionCannotReadOrModifyAnyOperationalAdminResource() throws Exception {
		for (String path : new String[]{"/api/admin/dashboard", "/api/admin/customers", "/api/admin/contracts", "/api/admin/claims"}) {
			mvc.perform(get(path).with(user(new MemberPrincipal(demo)))).andExpect(status().isForbidden());
		}
		for (String path : new String[]{"/api/admin/weather/collections", "/api/admin/weather/collection-jobs/1/retry", "/api/admin/claims/1/weather-station"}) {
			mvc.perform(post(path).with(csrf()).with(user(new MemberPrincipal(demo)))).andExpect(status().isForbidden());
		}
		verifyNoInteractions(accounts);
	}

	@Test void unavailableAccountNeverLeaksDetailsOrCreatesAuthenticatedSession() throws Exception {
		when(accounts.principal()).thenThrow(new DataAccessResourceFailureException("private database detail"));
		var session = new MockHttpSession();
		String body = mvc.perform(post(PATH).session(session).with(csrf()).header("Origin", ORIGIN))
			.andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("ADMIN_DEMO_UNAVAILABLE")).andReturn().getResponse().getContentAsString();
		assertThat(body).doesNotContain("private database detail"); assertThat(session.getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
	}

	@Test void normalWorkerPasswordLoginAndCsrfLogoutStillWork() throws Exception {
		var worker = member(7, encoder.encode("worker-password"), MemberRole.WORKER);
		when(members.loadUserByUsername("member-7")).thenReturn(new MemberPrincipal(worker)); when(members.current(7)).thenReturn(worker);
		var session = (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials("member-7", "worker-password"))).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
		mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("WORKER"));
		mvc.perform(post("/api/auth/logout").session(session).header("X-CSRF-TOKEN", csrfToken(session))).andExpect(status().isNoContent()); verifyNoInteractions(accounts);
	}

	String csrfToken(MockHttpSession session) throws Exception {
		return JsonPath.read(mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.token");
	}
	static Member member(long id, String password, MemberRole role) {
		Member result = new Member("member-" + id, password, "Test member", role); ReflectionTestUtils.setField(result, "id", id); return result;
	}
}
