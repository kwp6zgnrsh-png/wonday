package com.wonday.insurance.internalfarm;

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

@Configuration(proxyBeanMethods = false)
class FarmServiceSecurityConfig {

	@Bean
	@Order(1)
	SecurityFilterChain farmServiceSecurityFilterChain(HttpSecurity http,
			@Value("${insurance.internal.farm-service-token:}") String token) throws Exception {
		return http.securityMatcher("/api/internal/farm/**")
			// 서버 전용 경로에만 적용한다. 기존 보험 앱의 세션·CSRF 인증은 유지한다.
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests(auth -> auth
				.requestMatchers(HttpMethod.GET, "/api/internal/farm/workers/*/insurance-status").hasAuthority("FARM_SERVICE")
				.anyRequest().denyAll())
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, exception) -> FarmServiceTokenFilter.writeError(response,
					401, "INVALID_SERVICE_TOKEN", "서버 인증 토큰을 확인해 주세요."))
				.accessDeniedHandler((request, response, exception) -> FarmServiceTokenFilter.writeError(response,
					403, "SERVICE_ACCESS_DENIED", "이 API를 호출할 권한이 없습니다.")))
			.addFilterBefore(new FarmServiceTokenFilter(token), AnonymousAuthenticationFilter.class)
			.build();
	}
}
