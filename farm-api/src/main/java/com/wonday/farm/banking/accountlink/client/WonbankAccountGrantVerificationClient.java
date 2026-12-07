package com.wonday.farm.banking.accountlink.client;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankAccountGrantVerificationClient {

	private static final String PATH = "/api/internal/account-grants/verify";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	public WonbankAccountGrantVerificationClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankAccountGrantVerificationResponse verify(WonbankAccountGrantVerificationRequest request,
		long expectedLinkId) {
		Objects.requireNonNull(request, "계좌 동의 검증 요청이 필요합니다.");

		if (expectedLinkId <= 0) {
			throw new IllegalArgumentException("원뱅킹 회원 연결 ID가 필요합니다.");
		}

		WonbankHttpResponse response = http.post(PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankAccountGrantVerificationResponse verified = readSuccess(response.body());

		if (verified.linkId() != expectedLinkId || !verified.externalMemberId().equals(request.externalMemberId())
			|| !verified.accountRef().equals(request.accountRef()) || !verified.grantRef().equals(request.grantRef())
			|| verified.scope() != request.scope()) {

			throw invalidResponse();
		}

		return verified;
	}

	private String encode(WonbankAccountGrantVerificationRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("계좌 동의 검증 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankAccountGrantVerificationResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);
		JsonNode linkId = body.get("linkId");

		if (linkId == null || !linkId.isIntegralNumber() || !linkId.canConvertToLong() || linkId.longValue() <= 0) {

			throw invalidResponse();
		}

		try {
			return new WonbankAccountGrantVerificationResponse(linkId.longValue(),
				requiredText(body, "externalMemberId"), requiredText(body, "customerRef"),
				requiredText(body, "accountRef"), requiredText(body, "grantRef"),
				Purpose.valueOf(requiredText(body, "scope")), requiredText(body, "consentVersion"),
				nullableTime(body, "expiresAt"), OffsetDateTime.parse(requiredText(body, "checkedAt")));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private WonbankAccountLinkException rejected(WonbankHttpResponse response) {
		int status = response.statusCode();

		if (status == 401) {
			return authenticationFailed();
		}

		if (status != 400 && status != 403) {
			return unavailable();
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (status == 403 && "SERVICE_ACCESS_DENIED".equals(code)) {
			return authenticationFailed();
		}

		if (status == 403 && "ACCOUNT_GRANT_NOT_AUTHORIZED".equals(code)) {
			return new WonbankAccountLinkException(HttpStatus.FORBIDDEN, "WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED",
				"사용 가능한 급여 계좌 동의를 확인할 수 없습니다.");
		}

		if (status == 400 && "INVALID_REQUEST".equals(code)) {
			return new WonbankAccountLinkException(HttpStatus.BAD_REQUEST, "INVALID_WONBANK_ACCOUNT_INFORMATION",
				"계좌와 동의 정보를 확인해 주세요.");
		}

		return unavailable();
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

	private @Nullable OffsetDateTime nullableTime(JsonNode body, String field) {
		JsonNode value = body.get(field);

		// 필드 누락과 무기한 동의를 구분한다.
		if (value == null) {
			throw invalidResponse();
		}

		if (value.isNull()) {
			return null;
		}

		return OffsetDateTime.parse(requiredText(body, field));
	}

	private WonbankAccountLinkException authenticationFailed() {
		return new WonbankAccountLinkException(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_AUTHENTICATION_FAILED",
			"원뱅킹 서버 인증 설정을 확인해야 합니다.");
	}

	private WonbankAccountLinkException unavailable() {
		return new WonbankAccountLinkException(HttpStatus.SERVICE_UNAVAILABLE,
			"WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE", "현재 원뱅킹 계좌 동의를 확인할 수 없습니다.");
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}