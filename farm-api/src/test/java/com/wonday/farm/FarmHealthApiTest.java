package com.wonday.farm;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.wonday.farm.auth.SecurityConfig;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@Tag("integration")
@WebMvcTest(FarmHealthApi.class)
@Import(SecurityConfig.class)
class FarmHealthApiTest {

	@Autowired MockMvc mvc;

	@MockitoBean UserDetailsService userDetailsService;

	@Test
	void deploymentProbeSucceedsWithoutLogin() throws Exception {
		mvc.perform(get("/"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andExpect(content().json("{\"status\":\"UP\"}"));
	}

	@Test
	void memberEndpointStillRequiresLogin() throws Exception {
		mvc.perform(get("/api/auth/me"))
			.andExpect(status().isUnauthorized());
	}
}
