package com.wonday.insurance.member;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
public class AdminDemoSessionGuard extends OncePerRequestFilter {
	private final AdminDemoProperties properties;
	private final PublicAdminProperties publicAdmin;
	@Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof MemberPrincipal member) {
			boolean demo = member.role() == MemberRole.DEMO_ADMIN;
			boolean legacyDemo = AdminDemoAccountService.LOGIN_ID.equalsIgnoreCase(member.getUsername()) && !demo;
			boolean publicDisabled = PublicAdminAccountService.LOGIN_ID.equalsIgnoreCase(member.getUsername()) && !publicAdmin.enabled();
			if (publicDisabled || legacyDemo || demo && !properties.enabled()) {
				var session = request.getSession(false); if (session != null) session.invalidate();
				SecurityContextHolder.clearContext(); response.setStatus(401);
				response.setHeader("Cache-Control", "no-store"); response.setContentType("application/json");
				response.getWriter().write(publicDisabled ? "{\"code\":\"ADMIN_PUBLIC_DISABLED\",\"message\":\"Public administrator session is disabled\"}"
					: "{\"code\":\"ADMIN_DEMO_DISABLED\",\"message\":\"Demo session is no longer available\"}");
				return;
			}
		}
		chain.doFilter(request, response);
	}
}
