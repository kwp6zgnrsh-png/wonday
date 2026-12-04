package com.wonday.wonbankapi.outbox.config;

import java.net.URI;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;

@Component
public class OutboxCallbackSettings {

	@Nullable
	private final URI farmUrl;

	private final String farmToken;

	@Nullable
	private final URI insuranceUrl;

	private final String insuranceToken;

	public OutboxCallbackSettings(@Value("${wonbank.outbox.callback.farm-url:}") String farmUrl,
		@Value("${wonbank.outbox.callback.farm-token:}") String farmToken,
		@Value("${wonbank.outbox.callback.insurance-url:}") String insuranceUrl,
		@Value("${wonbank.outbox.callback.insurance-token:}") String insuranceToken) {
		this.farmUrl = parseUrl(farmUrl, "농업 통지 URL");
		this.farmToken = validateToken(farmToken, "농업 통지 토큰");
		this.insuranceUrl = parseUrl(insuranceUrl, "보험 통지 URL");
		this.insuranceToken = validateToken(insuranceToken, "보험 통지 토큰");
	}

	public CallbackTarget requireTarget(ClientService clientService) {
		return switch (clientService) {
			case FARM -> requireConfigured(farmUrl, farmToken);
			case INSURANCE -> requireConfigured(insuranceUrl, insuranceToken);
			default -> throw new IllegalArgumentException("농업·보험 서비스만 외부 통지 대상입니다.");
		};
	}

	private CallbackTarget requireConfigured(@Nullable URI uri, String token) {
		if (uri == null || token.isEmpty()) {
			throw new OutboxDeliveryException("CALLBACK_NOT_CONFIGURED", "외부 통지 URL과 토큰을 설정해야 합니다.");
		}

		return new CallbackTarget(uri, token);
	}

	private static @Nullable URI parseUrl(String value, String name) {
		if (value == null || value.isBlank()) {
			return null;
		}

		try {
			URI uri = URI.create(value);

			boolean supportedScheme =
				"http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());

			if (!supportedScheme || uri.getHost() == null || uri.getUserInfo() != null || uri.getRawQuery() != null
				|| uri.getRawFragment() != null) {
				throw new IllegalArgumentException();
			}

			return uri;
		} catch (IllegalArgumentException exception) {
			throw new IllegalStateException(name + "은 사용자 정보·쿼리·fragment가 없는 HTTP(S) URL이어야 합니다.", exception);
		}
	}

	private static String validateToken(String value, String name) {
		if (value == null || value.isBlank()) {
			return "";
		}

		boolean invalid = value.chars().anyMatch(character -> character <= 32 || character >= 127);

		if (invalid) {
			throw new IllegalStateException(name + "에 공백·개행·비ASCII 문자를 사용할 수 없습니다.");
		}

		return value;
	}

	public record CallbackTarget(URI uri, String token) {

		@Override
		public String toString() {
			return "CallbackTarget[REDACTED]";
		}
	}
}