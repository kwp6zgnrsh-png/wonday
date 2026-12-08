package com.wonday.wonbankapi.memberlink.security;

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
public class MemberLinkSecurityConfig {

	@Bean
	@Order(1)
	public SecurityFilterChain memberLinkSecurityFilterChain(HttpSecurity http,
		@Value("${wonbank.member-link.farm-service-token:}") String farmToken,
		@Value("${wonbank.member-link.insurance-service-token:}") String insuranceToken) throws Exception {
		MemberLinkServiceTokenFilter tokenFilter = new MemberLinkServiceTokenFilter(farmToken, insuranceToken);

		return http.securityMatcher("/api/internal/member-links", "/api/internal/member-links/**",
				"/api/internal/account-verifications", "/api/internal/account-verifications/**",
				"/api/internal/one-won-verifications", "/api/internal/one-won-verifications/**",
				"/api/internal/premium-payments", "/api/internal/premium-payments/**", "/api/internal/claim-payouts",
				"/api/internal/claim-payouts/**", "/api/internal/salary-payments", "/api/internal/salary-payments/**",
				"/api/internal/transactions", "/api/internal/transactions/**", "/api/internal/account-grants",
				"/api/internal/account-grants/**", "/api/internal/honey/balance")
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			.authorizeHttpRequests(auth -> auth
				// 농업 서버의 급여 지급
				.requestMatchers(HttpMethod.POST, "/api/internal/salary-payments")
				.hasAuthority("FARM_SERVICE")

				// 보험 서버의 보험료 납부·보험금 지급
				.requestMatchers(HttpMethod.POST, "/api/internal/premium-payments",
					"/api/internal/premium-payments/resolve", "/api/internal/honey/balance", "/api/internal/claim-payouts",
					"/api/internal/claim-payouts/resolve")
				.hasAuthority("INSURANCE_SERVICE")

				// 농업 서버의 급여 결과 조회
				.requestMatchers(HttpMethod.GET, "/api/internal/transactions/salary-payments/{workAssignmentId}")
				.hasAuthority("FARM_SERVICE")

				// 보험 서버의 보험료·보험금 결과 조회
				.requestMatchers(HttpMethod.GET, "/api/internal/transactions/premium-payments",
					"/api/internal/transactions/claim-payouts/{payoutId}")
				.hasAuthority("INSURANCE_SERVICE")

				// 두 서버의 회원 연결·계좌 확인·1원 인증
				.requestMatchers(HttpMethod.POST, "/api/internal/member-links", "/api/internal/account-verifications",
					"/api/internal/one-won-verifications",
					"/api/internal/one-won-verifications/{verificationRef}/confirm",
					"/api/internal/one-won-verifications/{verificationRef}/resolve")
				.hasAuthority("MEMBER_LINK_SERVICE")

				// 농업·보험 서버는 자신의 서비스에 속한 계좌 동의만 검증한다.
				.requestMatchers(HttpMethod.POST, "/api/internal/account-grants/verify")
				.hasAnyAuthority("FARM_SERVICE", "INSURANCE_SERVICE")

				.requestMatchers(HttpMethod.POST, "/api/internal/salary-payments",
					"/api/internal/salary-payments/resolve")
				.hasAuthority("FARM_SERVICE")

				.anyRequest()
				.denyAll())
			.exceptionHandling(errors -> errors.authenticationEntryPoint(
					(request, response, exception) -> MemberLinkServiceTokenFilter.writeError(response, 401,
						"INVALID_SERVICE_TOKEN", "서버 인증 토큰을 확인해 주세요."))
				.accessDeniedHandler(
					(request, response, exception) -> MemberLinkServiceTokenFilter.writeError(response, 403,
						"SERVICE_ACCESS_DENIED", "이 API를 호출할 권한이 없습니다.")))
			.addFilterBefore(tokenFilter, AnonymousAuthenticationFilter.class)
			.build();
	}
}