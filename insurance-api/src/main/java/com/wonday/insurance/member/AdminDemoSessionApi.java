package com.wonday.insurance.member;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth/admin-demo-session")
class AdminDemoSessionApi {
	private final AdminDemoProperties properties;
	private final AdminDemoAccountService accounts;
	private final MemberService members;
	private final CompositeSessionAuthenticationStrategy sessionStrategy;
	private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

	AdminDemoSessionApi(AdminDemoProperties properties, AdminDemoAccountService accounts, MemberService members, CsrfTokenRepository csrfTokens) {
		this.properties = properties; this.accounts = accounts; this.members = members;
		this.sessionStrategy = new CompositeSessionAuthenticationStrategy(List.of(
			new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokens)));
	}

	@GetMapping
	ResponseEntity<Availability> availability() {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Availability(properties.enabled(), true));
	}

	@PostMapping
	ResponseEntity<?> prepare(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
		if (!properties.enabled()) return error(HttpStatus.NOT_FOUND, "ADMIN_DEMO_DISABLED");
		// 공개 팀 시연용 진입이다. 일반 운영 인증을 대신하지 않으며 브라우저 진입 주소를 한정한다.
		if (!properties.allows(request.getHeader("Origin"))) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_ORIGIN_DENIED");
		try {
			if (authentication != null && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)) {
				if (!(authentication.getPrincipal() instanceof MemberPrincipal principal)) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_SESSION_CONFLICT");
				Member current = members.current(principal.memberId());
				if (current.getRole() != MemberRole.ADMIN && current.getRole() != MemberRole.DEMO_ADMIN) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_SESSION_CONFLICT");
				return identity(new MemberPrincipal(current));
			}
			MemberPrincipal principal = accounts.principal();
			Authentication authenticated = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
			// 익명 세션 ID와 CSRF 토큰을 회전한 뒤 기존 Spring Security 저장소에 인증을 보존한다.
			sessionStrategy.onAuthentication(authenticated, request, response);
			var context = SecurityContextHolder.createEmptyContext(); context.setAuthentication(authenticated);
			SecurityContextHolder.setContext(context); contexts.saveContext(context, request, response);
			return identity(principal);
		} catch (RuntimeException unavailable) {
			return error(HttpStatus.SERVICE_UNAVAILABLE, "ADMIN_DEMO_UNAVAILABLE");
		}
	}

	private static ResponseEntity<Identity> identity(MemberPrincipal principal) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Identity(principal.memberId(), principal.name(), principal.role()));
	}
	private static ResponseEntity<Failure> error(HttpStatus status, String code) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Failure(code, "Admin demo session could not be prepared"));
	}
	record Availability(boolean enabled, boolean publicPreview) {}
	record Identity(long id, String name, MemberRole role) {}
	record Failure(String code, String message) {}
}
