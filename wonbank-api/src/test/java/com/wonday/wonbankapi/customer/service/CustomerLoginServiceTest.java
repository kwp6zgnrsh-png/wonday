package com.wonday.wonbankapi.customer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import com.wonday.wonbankapi.customer.dto.LoginRequest;

@ExtendWith(MockitoExtension.class)
@DisplayName("고객 로그인 서비스 단위 테스트")
class CustomerLoginServiceTest {

	@Mock
	private AuthenticationManager manager;

	@Test
	@DisplayName("72바이트 경계의 비밀번호를 미인증 토큰으로 인증 관리자에 전달한다")
	void delegatesUnauthenticatedCredentialsAtByteLimit() {
		Authentication authenticated = UsernamePasswordAuthenticationToken.authenticated(1L, null, List.of());
		when(manager.authenticate(any())).thenReturn(authenticated);
		String password = "가".repeat(24);

		Authentication result = new CustomerLoginService(manager).authenticate(new LoginRequest("user1", password));

		ArgumentCaptor<Authentication> captor = ArgumentCaptor.forClass(Authentication.class);
		verify(manager).authenticate(captor.capture());
		assertThat(captor.getValue().isAuthenticated()).isFalse();
		assertThat(captor.getValue().getPrincipal()).isEqualTo("user1");
		assertThat(captor.getValue().getCredentials()).isEqualTo(password);
		assertThat(result).isSameAs(authenticated);
	}

	@Test
	@DisplayName("72바이트를 초과한 비밀번호는 인증 관리자 호출 전에 거부한다")
	void rejectsOversizedPassword() {
		assertThatThrownBy(() -> new CustomerLoginService(manager)
			.authenticate(new LoginRequest("user1", "가".repeat(25))))
			.isInstanceOf(BadCredentialsException.class);
		verifyNoInteractions(manager);
	}

	@Test
	@DisplayName("인증 관리자의 자격 증명 오류를 성공 응답으로 바꾸지 않는다")
	void propagatesAuthenticationFailure() {
		when(manager.authenticate(any())).thenThrow(new BadCredentialsException("인증 실패"));
		assertThatThrownBy(() -> new CustomerLoginService(manager)
			.authenticate(new LoginRequest("user1", "wrong-password")))
			.isInstanceOf(BadCredentialsException.class);
	}
}
