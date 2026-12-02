package com.wonday.wonbankapi.customer.api;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.customer.dto.CustomerMeResponse;
import com.wonday.wonbankapi.customer.dto.LoginRequest;
import com.wonday.wonbankapi.customer.dto.SignupRequest;
import com.wonday.wonbankapi.customer.dto.SignupResponse;
import com.wonday.wonbankapi.customer.service.CustomerLoginService;
import com.wonday.wonbankapi.customer.service.CustomerQueryService;
import com.wonday.wonbankapi.customer.service.CustomerSignupService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class CustomerAuthApi {

	private final CustomerSignupService signupService;
	private final CustomerLoginService loginService;
	private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
	private final SecurityContextRepository securityContextRepository;
	private final CustomerQueryService queryService;

	@GetMapping("/csrf")
	public CsrfResponse csrf(CsrfToken token) {
		return new CsrfResponse(token.getHeaderName(), token.getToken());
	}

	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
		return signupService.signup(request);
	}

	@PostMapping("/login")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void login(@Valid @RequestBody LoginRequest request, HttpServletRequest servletRequest,
		HttpServletResponse servletResponse) {
		Authentication authentication = loginService.authenticate(request);

		sessionAuthenticationStrategy.onAuthentication(authentication, servletRequest, servletResponse);

		SecurityContext context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(authentication);

		SecurityContextHolder.setContext(context);

		securityContextRepository.saveContext(context, servletRequest, servletResponse);
	}

	@GetMapping("/me")
	public CustomerMeResponse me(@AuthenticationPrincipal CustomerPrincipal principal) {
		return queryService.me(principal.getCustomerId());
	}

	public record CsrfResponse(String headerName, String token) {
	}
}