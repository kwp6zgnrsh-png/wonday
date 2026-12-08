package com.wonday.farm.auth;

import jakarta.servlet.DispatcherType;

import java.util.List;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;

@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokens,
		SecurityContextRepository contexts) throws Exception {
		// 로그인 API도 기존 필터 체인의 세션 인증·CSRF·역할 검사를 사용한다.
		return http.authorizeHttpRequests(auth -> {
				// 서버 내부의 오류 처리를 허용해 CSRF 차단 시 설정된 403 응답을 유지한다.
				auth.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
				// 로그인 전에 토큰을 발급할 수 있게 하고, 본인 조회는 농업 계정 역할로 제한한다.
				auth.requestMatchers(HttpMethod.GET, "/", "/api/auth/csrf")
					.permitAll()
					.requestMatchers(HttpMethod.POST, LoginRequestFilter.LOGIN_PATH)
					.permitAll()
					// 가입 전에도 요청할 수 있지만 기존 CSRF 검사는 그대로 적용한다.
					.requestMatchers(HttpMethod.POST, "/api/auth/signup")
					.permitAll()
					.requestMatchers(HttpMethod.GET, "/api/auth/me")
					.hasAnyRole("EMPLOYER", "WORKER")
					// 일반 모집 마감은 확정 근무를 유지하며 고용주 세션·기존 CSRF를 사용한다.
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/schedules/*/recruitment-close/preview")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.POST, "/api/job-postings/*/schedules/*/recruitment-close")
					.hasRole("EMPLOYER")
					// 날짜 전체 취소는 고용주 본인 공고만 허용하고 기존 CSRF 검사를 유지한다.
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/schedules/*/work-cancellations/preview")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.POST, "/api/job-postings/*/schedules/*/work-cancellations")
					.hasRole("EMPLOYER")
					// 변경 결과는 당사자만 조회하고 사유 보완은 고용주만 수행한다.
					.requestMatchers(HttpMethod.GET, "/api/work-assignments/*/change")
					.hasAnyRole("EMPLOYER", "WORKER")
					.requestMatchers(HttpMethod.PUT, "/api/work-assignments/*/change/reason")
					.hasRole("EMPLOYER")
					// 조기 종료는 고용주 세션과 기존 CSRF 보호를 사용한다.
					.requestMatchers(HttpMethod.POST, "/api/work-assignments/*/early-end")
					.hasRole("EMPLOYER")
					// 내 지원 조회는 근로자 본인 세션을 사용한다.
					.requestMatchers(HttpMethod.GET, "/api/me/applications", "/api/me/applications/*",
						"/api/me/applications/*/history", "/api/me/applications/*/withdrawal")
					.hasRole("WORKER")
					// 보험 가입 상태는 근로자 본인 세션으로만 확인하며 서비스 토큰을 공개하지 않는다.
					.requestMatchers(HttpMethod.GET, "/api/me/insurance-status")
					.hasRole("WORKER")
					// 급여 계좌는 근로자 본인만 관리한다. 쓰기 요청의 기존 CSRF 검사는 유지한다.
					.requestMatchers(HttpMethod.GET, "/api/me/notifications", "/api/me/notifications/summary")
					.hasAnyRole("WORKER", "EMPLOYER")
					.requestMatchers(HttpMethod.PUT, "/api/me/notifications/*/read")
					.hasAnyRole("WORKER", "EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/me/job-preferences")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.PUT, "/api/me/job-preferences")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.GET, "/api/me/favorites", "/api/me/favorites/*")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.PUT, "/api/me/favorites/*")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.DELETE, "/api/me/favorites/*")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/schedules/*/applications/*/resume")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/me/resume")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.PUT, "/api/me/resume")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.GET, "/api/me/salary-account")
					.hasAnyRole("WORKER", "EMPLOYER")
					.requestMatchers(HttpMethod.PUT, "/api/me/salary-account")
					.hasAnyRole("WORKER", "EMPLOYER")
					.requestMatchers(HttpMethod.DELETE, "/api/me/salary-account")
					.hasAnyRole("WORKER", "EMPLOYER")
					// 근무 완료는 고용주 세션과 기존 CSRF 검사를 함께 사용한다.
					.requestMatchers(HttpMethod.POST, "/api/work-assignments/*/completion")
					.hasRole("EMPLOYER")
					// 개인별 시작 전 취소도 고용주 세션과 기존 CSRF 보호를 사용한다.
					.requestMatchers(HttpMethod.POST, "/api/work-assignments/*/cancellation")
					.hasRole("EMPLOYER")
					// 날짜별 지원은 근로자 세션과 기존 CSRF 검사를 사용한다.
					.requestMatchers(HttpMethod.POST, "/api/job-postings/*/applications")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.POST, "/api/job-postings")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/job-postings/mine")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/job-postings/options")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/job-search/options")
					.hasAnyRole("WORKER", "EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/search-region")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.PUT, "/api/job-postings/*/search-region")
					.hasRole("EMPLOYER")
					// 새 선정과 조건 재확인은 기존 농업 세션·CSRF 보호를 그대로 사용한다.
					.requestMatchers(HttpMethod.POST, "/api/job-postings/*/schedules/*/applications/*/selection")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.POST, "/api/me/applications/*/condition-confirmation",
						"/api/me/applications/*/withdrawal")
					.hasRole("WORKER")
					// WORK-01: 지원자 개인정보는 고용주 세션에서만 조회한다.
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/applicant-groups")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.GET, "/api/job-postings/*/schedules/*/applications",
						"/api/job-postings/*/schedules/*/applications/*",
						"/api/job-postings/*/schedules/*/applications/*/contact")
					.hasRole("EMPLOYER")
					// /mine의 고용주 규칙을 먼저 적용하고 근로자의 목록·상세 조회를 구분한다.
					.requestMatchers(HttpMethod.GET, "/api/job-postings", "/api/job-postings/*")
					.hasRole("WORKER")
					.requestMatchers(HttpMethod.PUT, "/api/job-postings/*/work-group")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.PUT, "/api/job-postings/*/schedules/*")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.POST, "/api/job-postings/*/schedules/*/cancel")
					.hasRole("EMPLOYER")
					.requestMatchers(HttpMethod.POST, "/api/me/banking/one-won-verifications",
						"/api/me/banking/one-won-verifications/*/confirm")
					.hasAnyRole("EMPLOYER", "WORKER")
					.requestMatchers(HttpMethod.GET, "/api/me/banking/one-won-verifications/current",
						"/api/me/banking/member-link", "/api/me/banking/salary-account")
					.hasAnyRole("EMPLOYER", "WORKER")
					.requestMatchers(HttpMethod.GET, "/api/work-assignments/*/salary-payment")
					.hasAnyRole("EMPLOYER", "WORKER")
					.anyRequest()
					.denyAll();
			})
			// 인증이 필요한 API를 세션 없이 호출하면 401을 반환한다.
			.exceptionHandling(
				exceptions -> exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED))
					.accessDeniedHandler((request, response, exception) -> {
						if (request.getMethod().equals("POST") && (request.getServletPath()
							.matches("/api/job-postings/[^/]+/schedules/[^/]+/applications/[^/]+/selection")
							|| request.getServletPath().matches("/api/me/applications/[^/]+/condition-confirmation"))
							&& !(exception instanceof CsrfException)) {
							boolean worker = request.getServletPath().startsWith("/api/me/");
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(worker ?
									"{\"code\":\"WORKER_ROLE_REQUIRED\",\"message\":\"근로자 본인만 조건을 재확인할 수 있습니다.\"}" :
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 본인 공고의 지원자만 선정할 수 있습니다.\"}");
						} else if (request.getMethod().equals("GET") && (request.getServletPath()
							.matches("/api/job-postings/[^/]+/schedules/[^/]+/applications(/[^/]+(/contact)?)?")
							|| request.getServletPath().matches("/api/job-postings/[^/]+/applicant-groups"))
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 본인 공고의 지원자만 조회할 수 있습니다.\"}");
						} else if (request.getMethod().equals("GET") && request.getServletPath()
							.matches("/api/me/applications(/[^/]+(/history)?)?")
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"WORKER_ROLE_REQUIRED\",\"message\":\"근로자 본인만 지원 내역을 조회할 수 있습니다.\"}");
						} else if (request.getServletPath().equals("/api/me/salary-account")
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write("{\"code\":\"FARM_MEMBER_ROLE_REQUIRED\","
									+ "\"message\":\"고용주와 근로자 본인만 급여 계좌를 관리할 수 있습니다.\"}");
						} else if (request.getMethod().equals("POST") && request.getServletPath()
							.matches("/api/job-postings/[^/]+/applications") && !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write("{\"code\":\"WORKER_ROLE_REQUIRED\",\"message\":\"근로자 계정만 공고에 지원할 수 있습니다.\"}");
						} else if (request.getMethod().equals("POST") && request.getServletPath()
							.matches("/api/work-assignments/[^/]+/cancellation")
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 본인 공고의 확정 근무를 취소할 수 있습니다.\"}");
						} else if (((request.getMethod().equals("GET") && request.getServletPath()
							.matches("/api/work-assignments/[^/]+/change")) || (request.getMethod().equals("PUT")
							&& request.getServletPath().matches("/api/work-assignments/[^/]+/change/reason")))
							&& !(exception instanceof CsrfException)) {
							boolean writing = !request.getMethod().equals("GET");
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(writing ?
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 본인 공고의 변경 사유를 보완할 수 있습니다.\"}" :
									"{\"code\":\"FARM_ROLE_REQUIRED\",\"message\":\"고용주 또는 근로자 계정만 본인의 변경 기록을 조회할 수 있습니다.\"}");
						} else if (((request.getMethod().equals("GET") && request.getServletPath()
							.matches("/api/job-postings/[^/]+/schedules/[^/]+/recruitment-close/preview")) || (
							request.getMethod().equals("POST") && request.getServletPath()
								.matches("/api/job-postings/[^/]+/schedules/[^/]+/recruitment-close")))
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 본인 공고의 모집만 마감할 수 있습니다.\"}");
						} else if (((request.getMethod().equals("GET") && request.getServletPath()
							.matches("/api/job-postings/[^/]+/schedules/[^/]+/work-cancellations/preview")) || (
							request.getMethod().equals("POST") && request.getServletPath()
								.matches("/api/job-postings/[^/]+/schedules/[^/]+/work-cancellations")))
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 본인 공고의 날짜 작업만 전체 취소할 수 있습니다.\"}");
						} else if (request.getServletPath().matches("/api/work-assignments/[^/]+/completion")
							&& request.getMethod().equals("POST") && !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write("{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 근무를 완료할 수 있습니다.\"}");
						} else if (request.getMethod().equals("POST") && request.getServletPath()
							.matches("/api/work-assignments/[^/]+/early-end")
							&& !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setHeader("Cache-Control", "no-store");
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 본인 공고의 조기 종료를 기록할 수 있습니다.\"}");
						} else if (request.getServletPath().equals("/api/job-postings") && request.getMethod()
							.equals("POST") && !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write("{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 공고를 등록할 수 있습니다.\"}");
						} else if (request.getServletPath().equals("/api/job-postings/mine") && request.getMethod()
							.equals("GET")) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 내 공고를 조회할 수 있습니다.\"}");
						} else if (request.getServletPath().matches("/api/job-postings/[^/]+/schedules/[^/]+")
							&& request.getMethod().equals("PUT") && !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write("{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 일정을 수정할 수 있습니다.\"}");
						} else if (request.getServletPath().matches("/api/job-postings/[^/]+/schedules/[^/]+/cancel")
							&& request.getMethod().equals("POST") && !(exception instanceof CsrfException)) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"EMPLOYER_ROLE_REQUIRED\",\"message\":\"고용주 계정만 날짜 모집을 취소할 수 있습니다.\"}");
						} else if (request.getMethod().equals("GET") && (
							request.getServletPath().equals("/api/job-postings") || request.getServletPath()
								.matches("/api/job-postings/[^/]+"))) {
							response.setStatus(HttpStatus.FORBIDDEN.value());
							response.setContentType("application/json;charset=UTF-8");
							response.getWriter()
								.write(
									"{\"code\":\"WORKER_ROLE_REQUIRED\",\"message\":\"근로자 계정만 공고 목록과 상세를 조회할 수 있습니다.\"}");
						} else {
							new AccessDeniedHandlerImpl().handle(request, response, exception);
						}
					}))
			.requestCache(AbstractHttpConfigurer::disable)
			.addFilterBefore(new LoginRequestFilter(), UsernamePasswordAuthenticationFilter.class)
			.csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
			.securityContext(context -> context.securityContextRepository(contexts).requireExplicitSave(true))
			.formLogin(AbstractHttpConfigurer::disable)
			// CSRF 토큰을 포함한 POST 요청으로 현재 세션을 종료하고 204를 반환한다.
			.logout(logout -> logout.logoutUrl("/api/auth/logout")
				.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
			.build();
	}

	@Bean
	AuthenticationManager authenticationManager(UserDetailsService users, PasswordEncoder encoder) {
		var provider = new DaoAuthenticationProvider(users);
		provider.setPasswordEncoder(encoder);
		return new ProviderManager(provider);
	}

	@Bean
	CsrfTokenRepository csrfTokenRepository() {
		return new HttpSessionCsrfTokenRepository();
	}

	@Bean
	SecurityContextRepository securityContextRepository() {
		return new HttpSessionSecurityContextRepository();
	}

	@Bean
	SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokens) {
		return new CompositeSessionAuthenticationStrategy(
			List.of(new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokens)));
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		// 같은 BCrypt 인코더를 계정 저장 시 해시 생성과 로그인 시 비밀번호 검증에 사용한다.
		return new BCryptPasswordEncoder();
	}
}
