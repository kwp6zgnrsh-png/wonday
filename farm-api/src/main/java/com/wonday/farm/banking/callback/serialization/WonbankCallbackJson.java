package com.wonday.farm.banking.callback.serialization;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankCallbackJson {

	private static final int MAX_BODY_BYTES = 65_536;

	private final ObjectMapper objectMapper;
	private final ObjectReader reader;

	public WonbankCallbackJson(ObjectMapper objectMapper) {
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

			// schemaVersion 1의 필드는 정확히 14개다.
			if (body == null || !body.isObject() || body.size() != 14) {
				throw invalidRequest();
			}

			if (positiveLong(body, "schemaVersion") != 1L) {
				throw invalidRequest();
			}

			return new WonbankTransactionSucceededEvent(1, text(body, "eventRef"), text(body, "eventType"),
				OffsetDateTime.parse(text(body, "occurredAt")), text(body, "clientService"),
				text(body, "transactionRef"), text(body, "transactionType"), text(body, "businessReference"),
				text(body, "sourceAccountRef"), text(body, "destinationAccountRef"), positiveLong(body, "amount"),
				text(body, "currency"), text(body, "status"), OffsetDateTime.parse(text(body, "completedAt")));
		} catch (JacksonException exception) {
			throw invalidRequest();
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidRequest();
		}
	}

	public String encode(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "검증된 이벤트가 필요합니다.");

		try {
			return objectMapper.writeValueAsString(event);
		} catch (JacksonException exception) {
			throw new IllegalStateException("원뱅킹 이벤트를 저장 형식으로 변환하지 못했습니다.");
		}
	}

	public String fingerprint(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "검증된 이벤트가 필요합니다.");

		// 검증된 값들을 고정 순서로 사용한다.
		// UUID와 시간대는 이벤트 생성자에서 이미 정규화했다.
		String canonical = String.join("\n", "farm:wonbank-callback:v1", Integer.toString(event.schemaVersion()),
			event.eventRef(), event.eventType(), event.occurredAt().toString(), event.clientService(),
			event.transactionRef(), event.transactionType(), event.businessReference(), event.sourceAccountRef(),
			event.destinationAccountRef(), Long.toString(event.amount()), event.currency(), event.status(),
			event.completedAt().toString());

		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");

			return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", exception);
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