package com.wonday.farm.banking.callback.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import jakarta.servlet.ServletException;

@DisplayName("원뱅킹 콜백 토큰의 권한 격리와 인증 정보 제거 단위 테스트")
class WonbankCallbackTokenFilterTest {

	private static final String TOKEN = "synthetic-callback-token";
	private final WonbankCallbackTokenFilter filter = new WonbankCallbackTokenFilter(TOKEN);

	@AfterEach
	void clearSecurityContext() {
		SecurityContextHolder.clearContext();
	}

	@ParameterizedTest
	@ValueSource(strings = {"Bearer ", "bEaReR "})
	@DisplayName("정확한 토큰만 콜백 권한을 부여하고 토큰·세션을 인증 정보에 남기지 않는다")
	void authenticatesWithoutRetainingToken(String prefix) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/internal/wonbank/transaction-events");
		request.addHeader("Authorization", prefix + TOKEN);
		MockHttpServletResponse response = new MockHttpServletResponse();
		AtomicBoolean invoked = new AtomicBoolean();
		filter.doFilter(request, response, (incoming, outgoing) -> {
			invoked.set(true);
			Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
			assertThat(authentication.getName()).isEqualTo("wonbank-callback");
			assertThat(authentication.getCredentials()).isNull();
			assertThat(authentication.getAuthorities()).extracting("authority").containsExactly("WONBANK_CALLBACK");
			assertThat(authentication.toString()).doesNotContain(TOKEN);
		});
		assertThat(invoked).isTrue();
		assertThat(request.getSession(false)).isNull();
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "Basic secret", "Bearer ", "Bearer wrong", "Bearer synthetic-callback-token extra", "Bearer 한글"})
	@DisplayName("누락·다른 방식·잘못된 토큰은 체인을 실행하지 않고 401로 거절한다")
	void rejectsInvalidHeader(String header) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		if (header != null) request.addHeader("Authorization", header);
		assertRejected(filter, request);
	}

	@Test
	@DisplayName("중복 헤더·길이 초과·비활성 토큰 설정을 거절한다")
	void rejectsAmbiguousAndUnconfiguredTokens() throws Exception {
		MockHttpServletRequest duplicate = new MockHttpServletRequest();
		duplicate.addHeader("Authorization", "Bearer " + TOKEN);
		duplicate.addHeader("Authorization", "Bearer " + TOKEN);
		assertRejected(filter, duplicate);
		MockHttpServletRequest oversized = new MockHttpServletRequest();
		oversized.addHeader("Authorization", "Bearer " + "a".repeat(513));
		assertRejected(filter, oversized);
		MockHttpServletRequest disabled = new MockHttpServletRequest();
		disabled.addHeader("Authorization", "Bearer " + TOKEN);
		assertRejected(new WonbankCallbackTokenFilter(""), disabled);
	}

	@Test
	@DisplayName("후속 처리 예외가 발생해도 콜백 권한을 스레드에 남기지 않는다")
	void clearsAuthenticationAfterChainFailure() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer " + TOKEN);
		assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), (incoming, outgoing) -> {
			throw new ServletException("synthetic-handler-failure");
		})).isInstanceOf(ServletException.class);
		assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"has space", "한글", "line\nbreak"})
	@DisplayName("형식이 잘못된 서버 토큰은 필터 생성 단계에서 거절한다")
	void refusesInvalidConfiguredToken(String token) {
		assertThatThrownBy(() -> new WonbankCallbackTokenFilter(token)).isInstanceOf(IllegalArgumentException.class);
	}

	private static void assertRejected(WonbankCallbackTokenFilter filter, MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request, response, chain);
		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(response.getContentType()).startsWith("application/json");
		assertThat(response.getContentAsString()).contains("INVALID_SERVICE_TOKEN").doesNotContain(TOKEN);
		assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
		assertThat(chain.getRequest()).isNull();
	}
}
