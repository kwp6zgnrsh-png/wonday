package com.wonday.wonbankapi.memberlink.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@NullMarked
final class MemberLinkServiceTokenFilter extends OncePerRequestFilter {

	private final boolean farmEnabled;
	private final boolean insuranceEnabled;

	private final byte[] farmTokenDigest;
	private final byte[] insuranceTokenDigest;

	MemberLinkServiceTokenFilter(String farmToken, String insuranceToken) {
		this.farmEnabled = !farmToken.isBlank();
		this.insuranceEnabled = !insuranceToken.isBlank();

		this.farmTokenDigest = digest(farmToken);
		this.insuranceTokenDigest = digest(insuranceToken);

		if (farmEnabled && insuranceEnabled && MessageDigest.isEqual(farmTokenDigest, insuranceTokenDigest)) {
			throw new IllegalStateException("농업·보험 회원 연결 토큰은 서로 달라야 합니다.");
		}
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws
		ServletException,
		IOException {
		response.setHeader("Cache-Control", "no-store");

		if (!farmEnabled && !insuranceEnabled) {
			writeError(response, 503, "MEMBER_LINK_UNAVAILABLE", "회원 연결 서버 인증이 설정되지 않았습니다.");
			return;
		}

		Enumeration<String> headers = request.getHeaders("Authorization");

		String header = headers.hasMoreElements() ? headers.nextElement() : null;

		if (headers.hasMoreElements() || header == null || header.length() > 8192 || !header.regionMatches(true, 0,
			"Bearer ", 0, 7)) {
			unauthorized(response);
			return;
		}

		byte[] suppliedDigest = digest(header.substring(7));

		ServiceCode serviceCode;

		if (farmEnabled && MessageDigest.isEqual(farmTokenDigest, suppliedDigest)) {
			serviceCode = ServiceCode.FARM;
		} else if (insuranceEnabled && MessageDigest.isEqual(insuranceTokenDigest, suppliedDigest)) {
			serviceCode = ServiceCode.INSURANCE;
		} else {
			unauthorized(response);
			return;
		}

		MemberLinkServicePrincipal principal = new MemberLinkServicePrincipal(serviceCode);

		List<SimpleGrantedAuthority> authorities = List.of(new SimpleGrantedAuthority("MEMBER_LINK_SERVICE"),
			new SimpleGrantedAuthority(serviceCode == ServiceCode.INSURANCE ? "INSURANCE_SERVICE" : "FARM_SERVICE"));

		UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
			principal, null, authorities);

		SecurityContext context = SecurityContextHolder.createEmptyContext();

		context.setAuthentication(authentication);
		SecurityContextHolder.setContext(context);

		try {
			chain.doFilter(request, response);
		} finally {
			SecurityContextHolder.clearContext();
		}
	}

	private static void unauthorized(HttpServletResponse response) throws IOException {
		writeError(response, 401, "INVALID_SERVICE_TOKEN", "서버 인증 토큰을 확인해 주세요.");
	}

	private static byte[] digest(String token) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", exception);
		}
	}

	static void writeError(HttpServletResponse response, int status, String code, String message) throws IOException {
		response.setStatus(status);
		response.setContentType("application/json;charset=UTF-8");

		response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
	}
}