package com.wonday.wonbankapi.auth.exception;

import org.jspecify.annotations.NullMarked;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
@NullMarked
public class SecurityAccessDeniedHandler implements AccessDeniedHandler {

	private final RequestMatcher protectedMutationMatcher = new OrRequestMatcher(
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/accounts"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/account-grants"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.DELETE, "/api/account-grants/*"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/admin/insurers/verification-accounts"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/admin/insurers/operating-accounts"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/admin/simulation-fundings"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/transfers"),
		PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/notifications/{notificationRef}/read"));
	private final AuthenticationTrustResolver trustResolver = new AuthenticationTrustResolverImpl();

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException exception) {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

		boolean authenticated =
			authentication != null && authentication.isAuthenticated() && !trustResolver.isAnonymous(authentication);

		boolean protectedCsrfFailure = exception instanceof CsrfException && protectedMutationMatcher.matches(request);

		if (protectedCsrfFailure && !authenticated) {
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}

		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
	}
}