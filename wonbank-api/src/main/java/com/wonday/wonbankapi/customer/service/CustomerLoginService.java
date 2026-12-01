package com.wonday.wonbankapi.customer.service;

import java.nio.charset.StandardCharsets;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import com.wonday.wonbankapi.customer.dto.LoginRequest;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CustomerLoginService {

	private final AuthenticationManager authenticationManager;

	public Authentication authenticate(LoginRequest request) {
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new BadCredentialsException("잘못된 로그인 정보입니다.");
		}

		UsernamePasswordAuthenticationToken authenticationRequest = UsernamePasswordAuthenticationToken.unauthenticated(
			request.loginId(), request.password());

		return authenticationManager.authenticate(authenticationRequest);
	}
}