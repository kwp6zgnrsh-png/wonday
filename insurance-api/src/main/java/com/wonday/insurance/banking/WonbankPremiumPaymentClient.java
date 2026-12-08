package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentException.Reason;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankPremiumPaymentClient {

	private static final String PATH = "/api/internal/premium-payments";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankPremiumPaymentClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankPremiumPaymentResponse pay(WonbankPremiumPaymentRequest request, String expectedSourceAccountRef) {
		Objects.requireNonNull(request, "보험료 수납 요청이 필요합니다.");

		String sourceAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(expectedSourceAccountRef);

		WonbankHttpResponse response = http.post(PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankPremiumPaymentResponse payment = readSuccess(response.body());

		validateMatches(request, sourceAccountRef, payment);

		return payment;
	}

	private String encode(WonbankPremiumPaymentRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("보험료 수납 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankPremiumPaymentResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			return new WonbankPremiumPaymentResponse(positiveLong(body, "contractId"),
				positiveLong(body, "installmentNumber"), requiredText(body, "transactionRef"),
				requiredText(body, "sourceAccountRef"), requiredText(body, "insurerAccountRef"),
				positiveLong(body, "amount"), requiredText(body, "currency"),
				OffsetDateTime.parse(requiredText(body, "completedAt")), PremiumPaymentAmounts.readHoney(body));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private void validateMatches(WonbankPremiumPaymentRequest request, String expectedSourceAccountRef,
		WonbankPremiumPaymentResponse response) {
		if (response.contractId() != request.contractId() || response.installmentNumber() != request.installmentNumber()
			|| response.amount() != request.amount() || response.honeyAmount() != request.honeyAmount() || !response.sourceAccountRef().equals(expectedSourceAccountRef)) {
			throw invalidResponse();
		}
	}

	private WonbankPremiumPaymentException rejected(WonbankHttpResponse response) {
		int status = response.statusCode();

		if (status == 401) {
			return failure(Reason.AUTHENTICATION_FAILED);
		}

		if (status != 400 && status != 403 && status != 409) {
			return failure(Reason.UNAVAILABLE);
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (status == 403 && "SERVICE_ACCESS_DENIED".equals(code)) {
			return failure(Reason.AUTHENTICATION_FAILED);
		}

		if (status == 403 && "PREMIUM_PAYMENT_NOT_AUTHORIZED".equals(code)) {
			return failure(Reason.NOT_AUTHORIZED);
		}

		if (status == 400 && "INVALID_REQUEST".equals(code)) {
			return failure(Reason.INVALID_REQUEST);
		}

		if (status == 409) {
			switch (code) {
				case "PREMIUM_PAYMENT_INSUFFICIENT_CASH" -> throw failure(Reason.INSUFFICIENT_CASH);
				case "PREMIUM_PAYMENT_INSUFFICIENT_HONEY" -> throw failure(Reason.INSUFFICIENT_HONEY);
				case "PREMIUM_PAYMENT_INSUFFICIENT_FUNDING" -> throw failure(Reason.INSUFFICIENT_FUNDING);
				default -> { }
			}
		}

		if (status == 409 && "PREMIUM_PAYMENT_CONFLICT".equals(code)) {
			return failure(Reason.CONFLICT);
		}

		return failure(Reason.UNAVAILABLE);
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

	private long positiveLong(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw invalidResponse();
		}

		return value.longValue();
	}

	private String requiredText(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isString() || value.asString().isBlank()) {
			throw invalidResponse();
		}

		return value.asString();
	}

	private WonbankPremiumPaymentException failure(Reason reason) {
		return new WonbankPremiumPaymentException(reason);
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}