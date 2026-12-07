package com.wonday.farm.banking.onewon.client;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankOneWonClient {

	private static final String PATH = "/api/internal/one-won-verifications";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	public WonbankOneWonClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankOneWonStartResponse start(WonbankOneWonStartRequest request, String requestKey) {
		Objects.requireNonNull(request, "인증 시작 요청이 필요합니다.");

		WonbankHttpResponse response = http.post(PATH, encode(request), requestKey);

		if (response.statusCode() != 201) {
			throw rejected(response);
		}

		JsonNode body = readObject(response.body());

		try {
			return new WonbankOneWonStartResponse(requiredText(body, "verificationRef"), requiredText(body, "status"),
				OffsetDateTime.parse(requiredText(body, "createdAt")),
				OffsetDateTime.parse(requiredText(body, "expiresAt")));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankOneWonConfirmResponse confirm(String verificationRef, WonbankOneWonConfirmRequest request,
		String requestKey) {
		Objects.requireNonNull(request, "인증번호 확인 요청이 필요합니다.");

		String normalizedRef = canonicalUuid(verificationRef);

		WonbankHttpResponse response = http.post(PATH + "/" + normalizedRef + "/confirm", encode(request), requestKey);

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		JsonNode body = readObject(response.body());
		WonbankOneWonConfirmResponse result;

		try {
			result = new WonbankOneWonConfirmResponse(requiredText(body, "verificationRef"),
				requiredText(body, "status"), positiveLong(body, "linkId"), requiredText(body, "accountRef"),
				OffsetDateTime.parse(requiredText(body, "verifiedAt")));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}

		if (!normalizedRef.equals(result.verificationRef())) {
			throw invalidResponse();
		}

		return result;
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankOneWonRecoveryResponse recover(String verificationRef, long memberId) {
		if (memberId <= 0) throw new IllegalArgumentException("회원 ID가 필요합니다.");
		String reference = canonicalUuid(verificationRef);
		WonbankHttpResponse response = http.post(PATH + "/" + reference + "/resolve",
			encode(Map.of("externalMemberId", Long.toString(memberId))), "one-won-resolve:" + reference);
		if (response.statusCode() != 200) throw rejected(response);
		JsonNode body = readObject(response.body());
		try {
			String returnedRef = canonicalUuid(requiredText(body, "verificationRef"));
			if (!reference.equals(returnedRef)) throw invalidResponse();
			JsonNode child = body.get("confirmation");
			if (child == null) throw invalidResponse();
			WonbankOneWonConfirmResponse confirmation = child.isNull() ? null : new WonbankOneWonConfirmResponse(
				requiredText(child, "verificationRef"), requiredText(child, "status"), positiveLong(child, "linkId"),
				requiredText(child, "accountRef"), OffsetDateTime.parse(requiredText(child, "verifiedAt")));
			return new WonbankOneWonRecoveryResponse(returnedRef,
				WonbankOneWonRecoveryResponse.Status.valueOf(requiredText(body, "status")),
				OffsetDateTime.parse(requiredText(body, "expiresAt")), confirmation);
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private String encode(Object request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			// 원본 요청과 예외는 식별정보를 포함할 수 있어 전달하지 않는다.
			throw new IllegalStateException("원뱅킹 1원 인증 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankOneWonException rejected(WonbankHttpResponse response) {
		int status = response.statusCode();

		if (status == 401) {
			return new WonbankOneWonException(Reason.AUTHENTICATION_FAILED);
		}

		if (status != 400 && status != 403 && status != 404 && status != 409 && status != 410 && status != 429) {

			return new WonbankOneWonException(Reason.UNAVAILABLE);
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (status == 403 && ("SERVICE_ACCESS_DENIED".equals(code) || "INVALID_SERVICE_TOKEN".equals(code))) {
			return new WonbankOneWonException(Reason.AUTHENTICATION_FAILED);
		}

		if (status == 403 && "INVALID_VERIFICATION_CODE".equals(code)) {
			return new WonbankOneWonException(Reason.INVALID_CODE, remainingAttempts(body));
		}

		if (status == 410 && "ONE_WON_EXPIRED".equals(code)) {
			return new WonbankOneWonException(Reason.EXPIRED, 0);
		}

		if (status == 429 && "ONE_WON_ATTEMPTS_EXCEEDED".equals(code)) {
			return new WonbankOneWonException(Reason.LOCKED, 0);
		}

		if (status == 400 && "INVALID_REQUEST".equals(code)) {
			return new WonbankOneWonException(Reason.INVALID_REQUEST);
		}

		if (status == 404 && "RESOURCE_NOT_FOUND".equals(code)) {
			return new WonbankOneWonException(Reason.NOT_FOUND);
		}

		if (status == 403 && ("ACCESS_DENIED".equals(code) || "CUSTOMER_UNAVAILABLE".equals(code))) {
			return new WonbankOneWonException(Reason.NOT_AUTHORIZED);
		}

		if (status == 409 && isKnownConflict(code)) {
			return new WonbankOneWonException(Reason.CONFLICT);
		}

		return new WonbankOneWonException(Reason.UNAVAILABLE);
	}

	private boolean isKnownConflict(String code) {
		return switch (code) {
			case "REQUEST_CONFLICT", "ONE_WON_ALREADY_PENDING", "EXTERNAL_MEMBER_ALREADY_LINKED", "ACCOUNT_UNAVAILABLE",
				 "ONE_WON_ALREADY_VERIFIED", "ONE_WON_CANCELLED", "MEMBER_LINK_CHANGED" -> true;
			default -> false;
		};
	}

	private int remainingAttempts(JsonNode body) {
		JsonNode value = body.get("remainingAttempts");

		if (value == null || !value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) {

			throw invalidResponse();
		}

		return value.intValue();
	}

	private JsonNode readObject(String payload) {
		try {
			JsonNode body = responseReader.readTree(payload);

			if (body == null || !body.isObject()) {
				throw invalidResponse();
			}

			return body;
		} catch (JacksonException exception) {
			throw invalidResponse();
		}
	}

	private String requiredText(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isString() || value.asString().isBlank()) {

			throw invalidResponse();
		}

		return value.asString();
	}

	private long positiveLong(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {

			throw invalidResponse();
		}

		return value.longValue();
	}

	private String canonicalUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("인증 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("인증 참조값이 올바르지 않습니다.");
		}

		return normalized;
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}