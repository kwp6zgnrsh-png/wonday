package com.wonday.wonbankapi.memberlink.security;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import jakarta.servlet.ServletException;

@DisplayName("회원 연결 서버 토큰 필터 단위 테스트")
class MemberLinkServiceTokenFilterTest {

	private static final String FARM_TOKEN = "farm-test-token";
	private static final String INSURANCE_TOKEN = "insurance-test-token";

	@BeforeEach
	@AfterEach
	void clearSecurityContext() {
		SecurityContextHolder.clearContext();
	}

	@ParameterizedTest
	@CsvSource({"farm-test-token,FARM", "insurance-test-token,INSURANCE"})
	@DisplayName("서버별 토큰으로 호출자를 구분하고 토큰을 인증 정보에 남기지 않는다")
	void authenticatesServiceAndClearsContext(String token, ServiceCode serviceCode) throws Exception {
		MockHttpServletRequest request = request("bEaReR " + token);
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter().doFilter(request, response, (incoming, outgoing) -> {
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			assertThat(authentication).isNotNull();
			assertThat(authentication.getPrincipal()).isEqualTo(new MemberLinkServicePrincipal(serviceCode));
			assertThat(authentication.getCredentials()).isNull();
			assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
				.containsExactlyInAnyOrder("MEMBER_LINK_SERVICE",
					serviceCode == ServiceCode.INSURANCE ? "INSURANCE_SERVICE" : "FARM_SERVICE");
		});
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"Bearer wrong-token", "Basic abc", "Bearer", "Bearer "})
	@DisplayName("누락되거나 형식과 값이 잘못된 토큰은 401로 거부하고 다음 필터를 호출하지 않는다")
	void rejectsInvalidAuthorization(String header) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter().doFilter(request(header), response, (incoming, outgoing) -> fail("인증 실패 후 체인을 호출하면 안 된다"));
		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(response.getContentAsString()).contains("INVALID_SERVICE_TOKEN");
	}

	@Test
	@DisplayName("Authorization 헤더가 중복되거나 과도하게 길면 거부한다")
	void rejectsDuplicateAndOversizedHeaders() throws Exception {
		MockHttpServletRequest duplicate = request("Bearer " + FARM_TOKEN);
		duplicate.addHeader("Authorization", "Bearer " + INSURANCE_TOKEN);
		MockHttpServletResponse duplicateResponse = new MockHttpServletResponse();
		filter().doFilter(duplicate, duplicateResponse, (incoming, outgoing) -> fail("중복 헤더는 거부해야 한다"));
		assertThat(duplicateResponse.getStatus()).isEqualTo(401);
		MockHttpServletResponse oversizedResponse = new MockHttpServletResponse();
		filter().doFilter(request("Bearer " + "x".repeat(8192)), oversizedResponse,
			(incoming, outgoing) -> fail("과도한 헤더는 거부해야 한다"));
		assertThat(oversizedResponse.getStatus()).isEqualTo(401);
	}

	@Test
	@DisplayName("두 서버 토큰이 모두 미설정이면 503을 반환한다")
	void disablesIntegrationWhenTokensAreMissing() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		new MemberLinkServiceTokenFilter("", "").doFilter(request("Bearer " + FARM_TOKEN), response,
			(incoming, outgoing) -> fail("미설정 상태에서는 체인을 호출하면 안 된다"));
		assertThat(response.getStatus()).isEqualTo(503);
		assertThat(response.getContentAsString()).contains("MEMBER_LINK_UNAVAILABLE");
	}

	@Test
	@DisplayName("한쪽 토큰만 설정되면 설정된 서비스만 인증할 수 있다")
	void supportsOnlyConfiguredService() throws Exception {
		MemberLinkServiceTokenFilter filter = new MemberLinkServiceTokenFilter("", INSURANCE_TOKEN);
		MockHttpServletResponse farmResponse = new MockHttpServletResponse();
		filter.doFilter(request("Bearer " + FARM_TOKEN), farmResponse,
			(incoming, outgoing) -> fail("설정되지 않은 농업 서버를 인증하면 안 된다"));
		assertThat(farmResponse.getStatus()).isEqualTo(401);
		filter.doFilter(request("Bearer " + INSURANCE_TOKEN), new MockHttpServletResponse(),
			(incoming, outgoing) -> assertThat(
				SecurityContextHolder.getContext().getAuthentication().getPrincipal()).isEqualTo(
				new MemberLinkServicePrincipal(ServiceCode.INSURANCE)));
	}

	@Test
	@DisplayName("농업과 보험에 같은 토큰을 설정하면 구성을 거부한다")
	void rejectsSameTokenForBothServices() {
		assertThatThrownBy(() -> new MemberLinkServiceTokenFilter(FARM_TOKEN, FARM_TOKEN)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("하위 처리에서 예외가 발생해도 서버 인증 컨텍스트를 정리한다")
	void clearsContextWhenDownstreamFails() {
		assertThatThrownBy(() -> filter().doFilter(request("Bearer " + FARM_TOKEN), new MockHttpServletResponse(),
			(incoming, outgoing) -> {
				throw new ServletException("테스트 오류");
			})).isInstanceOf(ServletException.class);
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}

	private MemberLinkServiceTokenFilter filter() {
		return new MemberLinkServiceTokenFilter(FARM_TOKEN, INSURANCE_TOKEN);
	}

	private MockHttpServletRequest request(String authorization) {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/internal/member-links");
		if (authorization != null) {
			request.addHeader("Authorization", authorization);
		}
		return request;
	}
}
