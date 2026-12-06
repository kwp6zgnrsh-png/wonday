package com.wonday.insurance.banking;

import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banklink.WonbankMemberLinkException;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankMemberLinkClient {

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankMemberLinkClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankMemberLinkResponse link(WonbankMemberLinkRequest request) {
		Objects.requireNonNull(request, "원뱅킹 회원 연결 요청이 필요합니다.");

		WonbankHttpResponse response = http.post("/api/internal/member-links", encode(request));

		if (response.statusCode() == 200) {
			return readSuccess(response.body(), request);
		}

		throw rejected(response);
	}

	private String encode(WonbankMemberLinkRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			// 원본 요청이나 식별번호를 예외에 포함하지 않는다.
			throw new IllegalStateException("원뱅킹 회원 연결 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankMemberLinkResponse readSuccess(String payload, WonbankMemberLinkRequest request) {
		JsonNode body = readObject(payload);

		JsonNode linkId = body.get("linkId");

		if (linkId == null || !linkId.isIntegralNumber() || !linkId.canConvertToLong() || linkId.longValue() <= 0) {
			throw invalidResponse();
		}

		String customerRef = requiredText(body, "customerRef");
		String serviceCode = requiredText(body, "serviceCode");
		String externalMemberId = requiredText(body, "externalMemberId");

		if (!request.externalMemberId().equals(externalMemberId)) {
			throw invalidResponse();
		}

		try {
			return new WonbankMemberLinkResponse(linkId.longValue(), customerRef, serviceCode, externalMemberId);
		} catch (IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private WonbankMemberLinkException rejected(WonbankHttpResponse response) {
		int statusCode = response.statusCode();

		if (statusCode == 401) {
			return new WonbankMemberLinkException(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_AUTHENTICATION_FAILED",
				"원뱅킹 서버 인증 설정을 확인해야 합니다.");
		}

		if (statusCode == 429 || statusCode >= 500) {
			return unavailable();
		}

		if (statusCode != 400 && statusCode != 403 && statusCode != 404 && statusCode != 409) {
			return unavailable();
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (statusCode == 400 && "INVALID_REQUEST".equals(code)) {
			return new WonbankMemberLinkException(HttpStatus.BAD_REQUEST, "INVALID_WONBANK_MEMBER_INFORMATION",
				"원뱅킹 연결에 필요한 회원 정보를 확인해 주세요.");
		}

		if (statusCode == 403 && "CUSTOMER_UNAVAILABLE".equals(code)) {
			return new WonbankMemberLinkException(HttpStatus.FORBIDDEN, "WONBANK_CUSTOMER_UNAVAILABLE",
				"현재 연결할 수 없는 원뱅킹 고객 상태입니다.");
		}

		if (statusCode == 404 && "CUSTOMER_MATCH_NOT_FOUND".equals(code)) {
			return new WonbankMemberLinkException(HttpStatus.NOT_FOUND, "WONBANK_CUSTOMER_NOT_MATCHED",
				"회원 정보와 일치하는 원뱅킹 고객을 찾을 수 없습니다.");
		}

		if (statusCode == 409 && "EXTERNAL_MEMBER_ALREADY_LINKED".equals(code)) {
			return new WonbankMemberLinkException(HttpStatus.CONFLICT, "WONBANK_MEMBER_ALREADY_LINKED",
				"원뱅킹에 이미 연결된 회원입니다. 연결 상태를 확인해 주세요.");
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

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(Reason.INVALID_RESPONSE);
	}

	private WonbankMemberLinkException unavailable() {
		return new WonbankMemberLinkException(HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_MEMBER_LINK_UNAVAILABLE",
			"원뱅킹 회원 연결 서비스를 일시적으로 사용할 수 없습니다.");
	}
}