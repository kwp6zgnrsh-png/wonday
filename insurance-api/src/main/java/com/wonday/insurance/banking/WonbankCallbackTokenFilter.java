package com.wonday.insurance.banking;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/* kwp6zgnrsh */
final class WonbankCallbackTokenFilter extends OncePerRequestFilter {

	private final String token;

	WonbankCallbackTokenFilter(String token) {
		this.token = token;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws
		ServletException,
		IOException {
		response.setHeader("Cache-Control", "no-store");

		Enumeration<String> headers = request.getHeaders("Authorization");

		String header = headers.hasMoreElements() ? headers.nextElement() : null;

		if (headers.hasMoreElements() || token.isBlank() || header == null || header.length() > 8192
			|| !header.regionMatches(true, 0, "Bearer ", 0, 7) || !MessageDigest.isEqual(digest(token),
			digest(header.substring(7)))) {

			writeError(response, 401, "INVALID_SERVICE_TOKEN", "원뱅킹 콜백 인증 토큰을 확인해 주세요.");

			return;
		}

		SecurityContext context = SecurityContextHolder.createEmptyContext();

		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("wonbank-callback", null,
			List.of(new SimpleGrantedAuthority("WONBANK_CALLBACK"))));

		SecurityContextHolder.setContext(context);

		try {
			chain.doFilter(request, response);
		} finally {
			SecurityContextHolder.clearContext();
		}
	}

	private static byte[] digest(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.");
		}
	}

	static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");
		response.setHeader("Cache-Control", "no-store");

		response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
	}
}