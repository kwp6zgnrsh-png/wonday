package com.wonday.farm.banking.callback.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
public class WonbankCallbackSecurityConfig {

	@Bean
	@Order(2)
	public SecurityFilterChain wonbankCallbackSecurityFilterChain(HttpSecurity http,
		@Value("${farm.wonbank.callback-token:}") String token) throws Exception {
		return http.securityMatcher("/api/internal/wonbank/**")
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests(
				auth -> auth.requestMatchers(HttpMethod.POST, "/api/internal/wonbank/transaction-events")
					.hasAuthority("WONBANK_CALLBACK")
					.anyRequest()
					.denyAll())
			.exceptionHandling(errors -> errors.authenticationEntryPoint(
					(request, response, exception) -> WonbankCallbackTokenFilter.writeError(response, 401,
						"INVALID_SERVICE_TOKEN", "원뱅킹 콜백 인증 토큰을 확인해 주세요."))
				.accessDeniedHandler(
					(request, response, exception) -> WonbankCallbackTokenFilter.writeError(response, 403,
						"SERVICE_ACCESS_DENIED", "허용되지 않은 원뱅킹 콜백 요청입니다.")))
			.addFilterBefore(new WonbankCallbackTokenFilter(token), AnonymousAuthenticationFilter.class)
			.build();
	}
}