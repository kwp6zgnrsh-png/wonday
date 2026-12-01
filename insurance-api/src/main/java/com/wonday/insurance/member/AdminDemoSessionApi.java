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
	private final PublicAdminProperties publicAdmin;
	private final PublicAdminAccountService publicAccounts;
	private final CompositeSessionAuthenticationStrategy sessionStrategy;
	private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();

	AdminDemoSessionApi(AdminDemoProperties properties, AdminDemoAccountService accounts, MemberService members, CsrfTokenRepository csrfTokens,
		PublicAdminProperties publicAdmin, PublicAdminAccountService publicAccounts) {
		this.properties = properties; this.accounts = accounts; this.members = members;
		this.publicAdmin = publicAdmin; this.publicAccounts = publicAccounts;
		this.sessionStrategy = new CompositeSessionAuthenticationStrategy(List.of(
			new ChangeSessionIdAuthenticationStrategy(), new CsrfAuthenticationStrategy(csrfTokens)));
	}

	@GetMapping
	ResponseEntity<Availability> availability() {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Availability(properties.enabled(), true, publicAdmin.enabled()));
	}

	@PostMapping
	ResponseEntity<?> prepare(Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
		if (!publicAdmin.enabled() && !properties.enabled()) return error(HttpStatus.NOT_FOUND, "ADMIN_DEMO_DISABLED");
		// 합성 시연 모드는 기존 Origin 제한을 유지한다. 공개 ADMIN 모드는 방문자를 제한하지 않는다.
		if (!publicAdmin.enabled() && !properties.allows(request.getHeader("Origin"))) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_ORIGIN_DENIED");
		try {
			if (publicAdmin.enabled()) {
				// 명시적으로 공개한 프로젝트 운영 모드다. 방문자의 기존 회원 행을 승격하지 않는다.
				if (authentication != null && authentication.getPrincipal() instanceof MemberPrincipal principal) {
					Member current = members.current(principal.memberId());
					if (principal.role() == MemberRole.ADMIN && current.getRole() == MemberRole.ADMIN) return identity(new MemberPrincipal(current));
				}
				return authenticate(publicAccounts.principal(), request, response);
			}
			if (authentication != null && authentication.isAuthenticated() && !(authentication instanceof AnonymousAuthenticationToken)) {
				if (!(authentication.getPrincipal() instanceof MemberPrincipal principal)) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_SESSION_CONFLICT");
				Member current = members.current(principal.memberId());
				if (current.getRole() != MemberRole.ADMIN && current.getRole() != MemberRole.DEMO_ADMIN) return error(HttpStatus.FORBIDDEN, "ADMIN_DEMO_SESSION_CONFLICT");
				return identity(new MemberPrincipal(current));
			}
			return authenticate(accounts.principal(), request, response);
		} catch (RuntimeException unavailable) {
			return error(HttpStatus.SERVICE_UNAVAILABLE, "ADMIN_DEMO_UNAVAILABLE");
		}
	}

	private ResponseEntity<Identity> authenticate(MemberPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
		Authentication authenticated = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
		// 익명·이전 세션 ID와 CSRF를 교체한다. 비밀번호 로그인이나 브라우저 저장소는 사용하지 않는다.
		sessionStrategy.onAuthentication(authenticated, request, response);
		principal.eraseCredentials();
		var context = SecurityContextHolder.createEmptyContext(); context.setAuthentication(authenticated);
		SecurityContextHolder.setContext(context); contexts.saveContext(context, request, response);
		return identity(principal);
	}

	private static ResponseEntity<Identity> identity(MemberPrincipal principal) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Identity(principal.memberId(), principal.name(), principal.role()));
	}
	private static ResponseEntity<Failure> error(HttpStatus status, String code) {
		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Failure(code, "Admin demo session could not be prepared"));
	}
	record Availability(boolean enabled, boolean publicPreview, boolean publicAdmin) {}
	record Identity(long id, String name, MemberRole role) {}
	record Failure(String code, String message) {}
}
