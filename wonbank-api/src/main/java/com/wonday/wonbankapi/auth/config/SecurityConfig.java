package com.wonday.wonbankapi.auth.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.DispatcherTypeRequestMatcher;

import com.wonday.wonbankapi.auth.exception.SecurityAccessDeniedHandler;

import jakarta.servlet.DispatcherType;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokenRepository,
		SecurityContextRepository securityContextRepository, SecurityAccessDeniedHandler accessDeniedHandler) throws
		Exception {
		return http.authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, "/api/auth/csrf")
				.permitAll()
				.requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login")
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/auth/me")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/accounts")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.GET, "/api/accounts")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/fx/accounts", "/api/fx/quotes", "/api/fx/exchanges", "/api/fx/transfers").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/fx/operations/{requestRef}", "/api/fx/accounts/{accountRef}/number").hasRole("CUSTOMER")
                .requestMatchers(HttpMethod.GET, "/api/exchange-rates")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.GET, "/api/honey/balance")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/account-grants")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.GET, "/api/account-grants")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.DELETE, "/api/account-grants/*")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.GET, "/api/accounts/{accountRef}/transactions")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/transfers")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.GET, "/api/transfers/{transferRef}")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/admin/insurers/verification-accounts")
				.hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/simulation-fundings")
				.hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/rewards/pool-accounts").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/insurers/operating-accounts")
				.hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/notifications", "/api/notifications/unread-count")
				.hasRole("CUSTOMER")
				.requestMatchers(HttpMethod.POST, "/api/notifications/{notificationRef}/read")
				.hasRole("CUSTOMER")
				.requestMatchers(new AndRequestMatcher(new DispatcherTypeRequestMatcher(DispatcherType.ASYNC),
					PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/api/notifications/stream")))
				.permitAll()
				.requestMatchers(HttpMethod.GET, "/api/notifications/stream")
				.hasRole("CUSTOMER")
				.anyRequest()
				.denyAll())
			.csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository))
			.securityContext(
				context -> context.securityContextRepository(securityContextRepository).requireExplicitSave(true))
			.exceptionHandling(
				errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
					.accessDeniedHandler(accessDeniedHandler))
			.logout(logout -> logout.logoutUrl("/api/auth/logout")
				.invalidateHttpSession(true)
				.clearAuthentication(true)
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
			.requestCache(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.build();
	}

	@Bean
	public AuthenticationManager authenticationManager(UserDetailsService userDetailsService,
		PasswordEncoder passwordEncoder) {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);

		provider.setPasswordEncoder(passwordEncoder);

		return new ProviderManager(provider);
	}

	@Bean
	public CsrfTokenRepository csrfTokenRepository() {
		return new HttpSessionCsrfTokenRepository();
	}

	@Bean
	public SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	public SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokenRepository) {
		return new CompositeSessionAuthenticationStrategy(
			List.of(new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokenRepository)));
	}

	@Bean
	public PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
