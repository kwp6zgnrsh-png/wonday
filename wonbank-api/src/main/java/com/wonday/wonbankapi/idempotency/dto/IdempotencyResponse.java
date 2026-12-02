package com.wonday.wonbankapi.idempotency.dto;

public record IdempotencyResponse(int statusCode, String responsePayload) {

	public IdempotencyResponse {
		if (statusCode < 200 || statusCode > 599) {
			throw new IllegalArgumentException("응답 상태 코드는 200~599여야 합니다.");
		}

		if (responsePayload == null || responsePayload.isBlank()) {
			throw new IllegalArgumentException("응답 JSON이 필요합니다.");
		}
	}
}