package com.wonday.insurance.member;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.wonday.insurance.activity.OperatorFailureWriter;
import com.wonday.insurance.config.SecurityConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = AdminDemoSessionApi.class, properties = {"spring.datasource.url=", "insurance.admin-demo.enabled=false"})
@Import(SecurityConfig.class)
class AdminDemoDisabledTests {
	@Autowired MockMvc mvc;
	@MockitoBean OperatorFailureWriter operationalLogs;
	@MockitoBean MemberService members;
	@MockitoBean AdminDemoAccountService accounts;
	@MockitoBean PublicAdminAccountService publicAccounts;
	@Test void disabledModeNeverIssuesAnAdminSession() throws Exception {
		mvc.perform(get(AdminDemoSessionTests.PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
		mvc.perform(post(AdminDemoSessionTests.PATH).with(csrf()).header("Origin", "https://wonday-admin.kwp6zgnrsh.com"))
			.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ADMIN_DEMO_DISABLED"));
		mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized()); verifyNoInteractions(accounts);
	}
}
