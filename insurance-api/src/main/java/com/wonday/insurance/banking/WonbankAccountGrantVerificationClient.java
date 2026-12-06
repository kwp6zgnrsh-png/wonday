package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banklink.WonbankAccountLinkException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankAccountGrantVerificationClient {

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankAccountGrantVerificationClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankAccountGrantVerificationResponse verify(WonbankAccountGrantVerificationRequest request,
		long expectedLinkId, String expectedCustomerRef) {
		Objects.requireNonNull(request, "원뱅킹 계좌 동의 검증 요청이 필요합니다.");

		if (expectedLinkId <= 0) {
			throw new IllegalArgumentException("원뱅킹 회원 연결 ID가 필요합니다.");
		}

		String customerRef = WonbankAccountGrantVerificationRequest.canonicalUuid(expectedCustomerRef);

		WonbankHttpResponse response = http.post("/api/internal/account-grants/verify", encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankAccountGrantVerificationResponse verified = readSuccess(response.body());

		validateMatches(request, verified, expectedLinkId, customerRef);

		return verified;
	}

	private String encode(WonbankAccountGrantVerificationRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("원뱅킹 계좌 동의 검증 요청을 구성하지 못했습니다.");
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
		} catch (DateTimeException | IllegalArgumentException | NullPointerException exception) {
			// 원문 응답과 파싱 예외는 외부로 전달하지 않는다.
			throw invalidResponse();
		}
	}

	private void validateMatches(WonbankAccountGrantVerificationRequest request,
		WonbankAccountGrantVerificationResponse response, long expectedLinkId, String expectedCustomerRef) {
		if (response.linkId() != expectedLinkId || !response.customerRef().equals(expectedCustomerRef)
			|| !response.externalMemberId().equals(request.externalMemberId()) || !response.accountRef()
			.equals(request.accountRef()) || !response.grantRef().equals(request.grantRef())
			|| response.scope() != request.scope()) {
			throw invalidResponse();
		}
	}

	private WonbankAccountLinkException rejected(WonbankHttpResponse response) {
		int status = response.statusCode();

		if (status == 401) {
			return authenticationFailed();
		}

		if (status == 429 || status >= 500) {
			return unavailable();
		}

		if (status != 400 && status != 403) {
			return unavailable();
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (status == 403 && "ACCOUNT_GRANT_NOT_AUTHORIZED".equals(code)) {
			return new WonbankAccountLinkException(HttpStatus.FORBIDDEN, "WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED",
				"사용 가능한 계좌 동의를 확인할 수 없습니다.");
		}

		if (status == 403 && "SERVICE_ACCESS_DENIED".equals(code)) {
			return authenticationFailed();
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

	@Nullable
	private OffsetDateTime nullableTime(JsonNode body, String field) {
		JsonNode value = body.get(field);

		// 필드 누락은 계약 위반이고, 명시적인 null만 무기한으로 해석한다.
		if (value == null) {
			throw invalidResponse();
		}

		if (value.isNull()) {
			return null;
		}

		if (!value.isString() || value.asString().isBlank()) {
			throw invalidResponse();
		}

		return OffsetDateTime.parse(value.asString());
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
		return new WonbankCommunicationException(Reason.INVALID_RESPONSE);
	}
}