package com.wonday.farm.banking.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/* kwp6zgnrsh */
@ConfigurationProperties("farm.wonbank")
public record WonbankProperties(boolean enabled, URI baseUrl, String serviceToken, Duration connectTimeout,
						 Duration responseTimeout) {

	public WonbankProperties {
		if (baseUrl == null) {
			baseUrl = URI.create("http://127.0.0.1:8082");
		}

		if (connectTimeout == null) {
			connectTimeout = Duration.ofSeconds(3);
		}

		if (responseTimeout == null) {
			responseTimeout = Duration.ofSeconds(5);
		}

		String scheme = baseUrl.getScheme();
		String path = baseUrl.getPath();

		if (!("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)) || baseUrl.getHost() == null
			|| baseUrl.getUserInfo() != null || baseUrl.getQuery() != null || baseUrl.getFragment() != null || (
			path != null && !path.isEmpty() && !"/".equals(path))) {

			throw new IllegalArgumentException("원뱅킹 주소는 경로·인증정보·쿼리가 없는 HTTP(S) 서버 주소여야 합니다.");
		}

		validateTimeout(connectTimeout);
		validateTimeout(responseTimeout);

		if (enabled && (serviceToken == null || !serviceToken.matches("[\\x21-\\x7E]{1,512}"))) {
			throw new IllegalArgumentException("원뱅킹 연동 활성화 시 유효한 농업 서버 전용 토큰이 필요합니다.");
		}
	}

	private static void validateTimeout(Duration timeout) {
		if (timeout.isZero() || timeout.isNegative() || timeout.compareTo(Duration.ofSeconds(30)) > 0) {

			throw new IllegalArgumentException("원뱅킹 통신 제한 시간은 0초 초과 30초 이하여야 합니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankProperties[enabled=" + enabled + ", credentials=REDACTED]";
	}
}