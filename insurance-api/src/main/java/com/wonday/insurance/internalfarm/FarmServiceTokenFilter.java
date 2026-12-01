package com.wonday.insurance.internalfarm;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

// 농업 → 보험 전용 토큰만 사용한다. 브라우저 세션·보험 → 농업 토큰으로 대체하지 않는다.
final class FarmServiceTokenFilter extends OncePerRequestFilter {

	private final String token;

	FarmServiceTokenFilter(String token) {
		this.token = token;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setHeader("Cache-Control", "no-store");
		var headers = request.getHeaders("Authorization");
		String header = headers.hasMoreElements() ? headers.nextElement() : null;
		if (headers.hasMoreElements() || token.isBlank() || header == null || header.length() > 8192
				|| !header.regionMatches(true, 0, "Bearer ", 0, 7)
				|| !MessageDigest.isEqual(digest(token), digest(header.substring(7)))) {
			writeError(response, 401, "INVALID_SERVICE_TOKEN", "서버 인증 토큰을 확인해 주세요.");
			return;
		}
		var context = SecurityContextHolder.createEmptyContext();
		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("farm-service", null,
			List.of(new SimpleGrantedAuthority("FARM_SERVICE"))));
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
			throw new IllegalStateException("SHA-256 is unavailable");
		}
	}

	static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
	}
}
