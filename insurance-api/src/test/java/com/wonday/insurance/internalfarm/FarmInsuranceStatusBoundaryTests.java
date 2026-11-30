package com.wonday.insurance.internalfarm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.CannotCreateTransactionException;

class FarmInsuranceStatusBoundaryTests {

	@ParameterizedTest
	@ValueSource(strings = {"", "   "})
	void blankTokenConfigurationNeverGrantsAccess(String token) throws Exception {
		var request = new MockHttpServletRequest("GET", "/api/internal/farm/workers/31/insurance-status");
		request.addHeader("Authorization", "Bearer " + token);
		var response = new MockHttpServletResponse(); var chain = new MockFilterChain();
		new FarmServiceTokenFilter(token).doFilter(request, response, chain);
		assertThat(response.getStatus()).isEqualTo(401); assertThat(chain.getRequest()).isNull();
		assertThat(response.getContentAsString()).contains("INVALID_SERVICE_TOKEN");
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
	}

	@Test
	void databaseFailureReturnsFixed500ErrorInsteadOfNotInsuredOrInternalDetails() throws Exception {
		var service = mock(FarmInsuranceStatusService.class);
		var mvc = MockMvcBuilders.standaloneSetup(new FarmInsuranceStatusApi(service)).build();
		for (var exception : new RuntimeException[]{new DataAccessResourceFailureException("private database detail"),
			new CannotCreateTransactionException("private database detail")}) {
			doThrow(exception).when(service).find(31);
			String content = mvc.perform(get("/api/internal/farm/workers/31/insurance-status"))
				.andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INSURANCE_STATUS_UNAVAILABLE"))
				.andExpect(jsonPath("$.status").doesNotExist()).andExpect(header().string("Cache-Control", "no-store"))
				.andReturn().getResponse().getContentAsString();
			assertThat(content).doesNotContain("private database detail", "NOT_INSURED");
		}
	}
}
