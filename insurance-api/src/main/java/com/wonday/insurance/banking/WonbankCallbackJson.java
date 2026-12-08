package com.wonday.insurance.banking;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.HexFormat;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
class WonbankCallbackJson {

	private static final int MAX_BODY_BYTES = 65_536;

	private final ObjectMapper objectMapper;
	private final ObjectReader reader;

	WonbankCallbackJson(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
		this.reader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	public WonbankTransactionSucceededEvent read(String payload) {
		if (payload == null || payload.getBytes(StandardCharsets.UTF_8).length > MAX_BODY_BYTES) {

			throw invalidRequest();
		}

		try {
			JsonNode body = reader.readTree(payload);

			if (body == null || !body.isObject()) {
				throw invalidRequest();
			}

			long schemaVersion = positiveLong(body, "schemaVersion");

			if (!((schemaVersion == 1L && body.size() == 14 && !body.has("honeyAmount"))
				|| (schemaVersion == 2L && body.size() == 15 && body.has("honeyAmount")))) {
				throw invalidRequest();
			}

			return new WonbankTransactionSucceededEvent((int) schemaVersion, text(body, "eventRef"), text(body, "eventType"),
				OffsetDateTime.parse(text(body, "occurredAt")), text(body, "clientService"),
				text(body, "transactionRef"), text(body, "transactionType"), text(body, "businessReference"),
				text(body, "sourceAccountRef"), text(body, "destinationAccountRef"), positiveLong(body, "amount"),
				text(body, "currency"), text(body, "status"), OffsetDateTime.parse(text(body, "completedAt")), schemaVersion == 1L ? 0L : positiveLong(body, "honeyAmount"));
		} catch (JacksonException exception) {
			throw invalidRequest();
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidRequest();
		}
	}

	public String encode(WonbankTransactionSucceededEvent event) {
		try {
			return objectMapper.writeValueAsString(event);
		} catch (JacksonException exception) {
			throw new IllegalStateException("검증된 원뱅킹 이벤트를 저장 형식으로 변환하지 못했습니다.");
		}
	}

	public String fingerprint(WonbankTransactionSucceededEvent event) {
		// JSON 공백·필드 순서·시간대 표기에 영향을 받지 않는
		// 고정된 v1 순서로 모든 이벤트 필드를 비교한다.
		String canonical = String.join("\n", event.schemaVersion() == 1 ? "wonbank-callback:v1" : "wonbank-callback:v2", Integer.toString(event.schemaVersion()),
			event.eventRef(), event.eventType(), event.occurredAt().toString(), event.clientService(),
			event.transactionRef(), event.transactionType(), event.businessReference(), event.sourceAccountRef(),
			event.destinationAccountRef(), Long.toString(event.amount()), event.currency(), event.status(),
			event.completedAt().toString());
		if (event.schemaVersion() == 2) canonical += "\n" + event.honeyAmount();

		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");

			return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.");
		}
	}

	private String text(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isString() || value.asString().isBlank()) {

			throw invalidRequest();
		}

		return value.asString();
	}

	private long positiveLong(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {

			throw invalidRequest();
		}

		return value.longValue();
	}

	private ResponseStatusException invalidRequest() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "원뱅킹 콜백 이벤트 형식을 확인해 주세요.");
	}
}