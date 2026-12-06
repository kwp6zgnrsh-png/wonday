package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.wonday.insurance.activity.OperatorFailureWriter;
import com.wonday.insurance.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = {AdminDemoSessionApi.class, MemberAuthApi.class, LoginApi.class}, properties = "spring.datasource.url=")
@Import({SecurityConfig.class, MemberService.class})
class AdminDemoRevocationTests {
	@Autowired MockMvc mvc;
	@MockitoBean OperatorFailureWriter operationalLogs;
	@MockitoBean MemberService members;
	@MockitoBean AdminDemoAccountService accounts;
	@MockitoBean PublicAdminAccountService publicAccounts;
	@MockitoBean AdminDemoProperties mode;
	@MockitoBean MemberSignupService signupService;
	@Test void disablingModeRejectsAnAlreadyIssuedDemoSessionButKeepsRealAdmin() throws Exception {
		var demo = AdminDemoSessionTests.member(50, AdminDemoAccountService.DISABLED_PASSWORD, MemberRole.DEMO_ADMIN);
		when(members.current(50)).thenReturn(demo); when(mode.enabled()).thenReturn(true);
		var active = session(demo);
		mvc.perform(get("/api/auth/me").session(active)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("DEMO_ADMIN"));
		when(mode.enabled()).thenReturn(false);
		mvc.perform(get("/api/admin/dashboard").session(active)).andExpect(status().isUnauthorized()); assertThat(active.isInvalid()).isTrue();
		var write = session(demo); mvc.perform(post("/api/admin/weather/collections").session(write).with(csrf())).andExpect(status().isUnauthorized()); assertThat(write.isInvalid()).isTrue();
		var admin = AdminDemoSessionTests.member(77, "real-admin-hash", MemberRole.ADMIN); when(members.current(77)).thenReturn(admin);
		var real = session(admin); mvc.perform(get("/api/auth/me").session(real)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN")); assertThat(real.isInvalid()).isFalse();
	}
	@Test void legacyAdminPrivilegeOnReservedDemoAccountIsAlwaysRejected() throws Exception {
		var legacy = new Member(AdminDemoAccountService.LOGIN_ID, AdminDemoAccountService.DISABLED_PASSWORD, "Old demo", MemberRole.ADMIN);
		org.springframework.test.util.ReflectionTestUtils.setField(legacy, "id", 50L); when(mode.enabled()).thenReturn(true);
		mvc.perform(get("/api/admin/customers").session(session(legacy))).andExpect(status().isUnauthorized()); verifyNoInteractions(accounts);
	}
	private static MockHttpSession session(Member member) {
		var principal = new MemberPrincipal(member); var context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
		var session = new MockHttpSession(); session.setAttribute("SPRING_SECURITY_CONTEXT", context); return session;
	}
}
