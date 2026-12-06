package com.wonday.insurance.config;

import com.wonday.insurance.member.LoginFormRequestFilter;
import com.wonday.insurance.member.AdminDemoProperties;
import com.wonday.insurance.member.AdminDemoSessionGuard;
import com.wonday.insurance.member.PublicAdminProperties;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

@Configuration
@EnableConfigurationProperties({AdminDemoProperties.class, PublicAdminProperties.class})
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokens, AdminDemoProperties demo, PublicAdminProperties publicAdmin) throws Exception {
		return http
			.authorizeHttpRequests(auth -> auth
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				.requestMatchers(HttpMethod.GET, "/", "/api/auth/csrf", "/api/products", "/api/products/*", "/api/auth/admin-demo-session").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login", "/api/auth/admin-demo-session").permitAll()
				.requestMatchers(HttpMethod.GET, "/api/member/consent-draft").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/auth/me").hasAnyRole("WORKER", "ADMIN", "DEMO_ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/weather/stations", "/api/weather/stations/nearest").hasAnyRole("WORKER", "ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/weather/collections", "/api/admin/weather/collections/*").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/weather/collections").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/weather/collections/*/normalization").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/weather/collections/*/observations", "/api/admin/weather/batches/history").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/weather/collections/*/normalization").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/weather/collection-jobs", "/api/admin/weather/collection-jobs/*", "/api/admin/weather/collection-jobs/*/attempts").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/weather/collection-jobs/*/retry").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/contracts").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/contracts", "/api/contracts/*").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/claims", "/api/claims/*").hasRole("WORKER")
                .requestMatchers(HttpMethod.GET, "/api/claims/*/documents").hasRole("WORKER")
                .requestMatchers(HttpMethod.POST, "/api/claims/*/documents").hasRole("WORKER")
                .requestMatchers(HttpMethod.GET, "/api/admin/claims/*/documents", "/api/admin/claims/*/documents/*").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/claims", "/api/admin/claims/*", "/api/admin/claims/*/history").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/customers", "/api/admin/customers/*", "/api/admin/customers/*/contracts").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/contracts", "/api/admin/contracts/*").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/dashboard").hasRole("ADMIN")
				.requestMatchers("/api/admin/weather/batches").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/claims/intake-batches").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/admin/activity-logs").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/admin/activity-logs/monitor").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/claims/*/weather-station").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/claims/*/weather-station", "/api/admin/claims/*/reject").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/claims/*/hold", "/api/admin/claims/*/resume", "/api/admin/claims/*/approve").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/platform/salary-account").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/platform/link").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/platform/link").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/rewards/salary-account/checks").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/rewards/salary-account/checks", "/api/rewards/salary-account/latest").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/admin/claims/*/assessment-requests").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/admin/assessment-requests/*").hasRole("ADMIN")
				.requestMatchers(HttpMethod.POST, "/api/admin/assessment-requests/*/cancel").hasRole("ADMIN")
				.requestMatchers(HttpMethod.GET, "/api/banking/member-link").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/banking/member-link").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/banking/accounts").hasRole("WORKER")
				.requestMatchers(HttpMethod.PUT, "/api/banking/accounts/{purpose}").hasRole("WORKER")
				.requestMatchers(HttpMethod.DELETE, "/api/banking/accounts/{purpose}").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/contracts/{contractId}/premium-bills").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/contracts/{contractId}/premium-bills").hasRole("WORKER")
				.requestMatchers(HttpMethod.POST, "/api/contracts/{contractId}/premium-payments/{installmentNumber}").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/contracts/{contractId}/auto-payment").hasRole("WORKER")
				.requestMatchers(HttpMethod.PUT, "/api/contracts/{contractId}/auto-payment").hasRole("WORKER")
				.requestMatchers(HttpMethod.DELETE, "/api/contracts/{contractId}/auto-payment").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/claims/{claimId}/payout").hasRole("WORKER")
				.requestMatchers(HttpMethod.GET, "/api/admin/claims/{claimId}/payout").hasRole("ADMIN")
				.anyRequest().denyAll())
			.exceptionHandling(exceptions -> exceptions
				.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
			.requestCache(AbstractHttpConfigurer::disable)
			.csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
			.addFilterBefore(new LoginFormRequestFilter(), UsernamePasswordAuthenticationFilter.class)
			.addFilterBefore(new AdminDemoSessionGuard(demo, publicAdmin), AnonymousAuthenticationFilter.class)
			.formLogin(login -> login
				.loginPage("/api/auth/login")
				.loginProcessingUrl("/api/auth/login")
				.usernameParameter("loginId")
				.successHandler((request, response, authentication) ->
					response.setStatus(HttpStatus.NO_CONTENT.value()))
				.failureHandler((request, response, exception) ->
					response.setStatus(HttpStatus.UNAUTHORIZED.value())))
			.logout(logout -> logout
				.logoutUrl("/api/auth/logout")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
			.build();
	}

	@Bean
	CsrfTokenRepository csrfTokenRepository() { return new HttpSessionCsrfTokenRepository(); }

	@Bean
	PasswordEncoder passwordEncoder() {
		return new BCryptPasswordEncoder();
	}
}
