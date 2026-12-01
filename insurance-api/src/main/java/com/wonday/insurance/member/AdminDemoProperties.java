package com.wonday.insurance.member;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("insurance.admin-demo")
public record AdminDemoProperties(boolean enabled, List<String> allowedOrigins) {

	public AdminDemoProperties {
		allowedOrigins = allowedOrigins == null ? List.of() : List.copyOf(allowedOrigins);
		for (String origin : allowedOrigins) {
			URI uri = URI.create(origin);
			if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme())) || uri.getHost() == null
				|| uri.getUserInfo() != null || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null) {
				throw new IllegalArgumentException("Demo admin origins must be exact HTTP origins");
			}
		}
	}

	boolean allows(String origin) { return origin != null && allowedOrigins.contains(origin); }
}
