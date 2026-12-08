package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentException.Reason;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionResponse.Status;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankPremiumPaymentResolutionClient {

	private static final String PATH = "/api/internal/premium-payments/resolve";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankPremiumPaymentResolutionClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankPremiumPaymentResolutionResponse resolve(WonbankPremiumPaymentRequest request,
		String expectedSourceAccountRef) {
		Objects.requireNonNull(request, "정리할 기존 보험료 출금 요청이 필요합니다.");

		String sourceAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(expectedSourceAccountRef);

		WonbankHttpResponse response = http.post(PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankPremiumPaymentResolutionResponse result = readSuccess(response.body());

		validateMatches(request, sourceAccountRef, result);

		return result;
	}

	private String encode(WonbankPremiumPaymentRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("보험료 출금 시도 정리 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankPremiumPaymentResolutionResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			long contractId = positiveLong(body, "contractId");
			long installmentNumber = positiveLong(body, "installmentNumber");
			long attemptNumber = positiveLong(body, "attemptNumber");

			Status status = Status.valueOf(requiredText(body, "status"));

			JsonNode nextNode = requiredField(body, "nextAttemptNumber");
			JsonNode paymentNode = requiredField(body, "payment");

			Long nextAttemptNumber = nextNode.isNull() ? null : positiveLong(body, "nextAttemptNumber");

			WonbankPremiumPaymentResponse payment = paymentNode.isNull() ? null : readPayment(paymentNode);

			return new WonbankPremiumPaymentResolutionResponse(contractId, installmentNumber, attemptNumber, status,
				nextAttemptNumber, payment);
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private WonbankPremiumPaymentResponse readPayment(JsonNode body) {
		if (!body.isObject()) {
			throw invalidResponse();
		}

		return new WonbankPremiumPaymentResponse(positiveLong(body, "contractId"),
			positiveLong(body, "installmentNumber"), requiredText(body, "transactionRef"),
			requiredText(body, "sourceAccountRef"), requiredText(body, "insurerAccountRef"),
			positiveLong(body, "amount"), requiredText(body, "currency"),
			OffsetDateTime.parse(requiredText(body, "completedAt")), PremiumPaymentAmounts.readHoney(body));
	}

	private void validateMatches(WonbankPremiumPaymentRequest request, String expectedSourceAccountRef,
		WonbankPremiumPaymentResolutionResponse response) {
		if (response.contractId() != request.contractId() || response.installmentNumber() != request.installmentNumber()
			|| response.attemptNumber() != request.attemptNumber()) {
			throw invalidResponse();
		}

		if (response.status() == Status.PAID) {
			WonbankPremiumPaymentResponse payment = response.payment();

			if (payment == null || payment.amount() != request.amount() || payment.honeyAmount() != request.honeyAmount() || !payment.sourceAccountRef()
				.equals(expectedSourceAccountRef)) {
				throw invalidResponse();
			}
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

	private JsonNode requiredField(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null) {
			throw invalidResponse();
		}

		return value;
	}

	private long positiveLong(JsonNode body, String field) {
		JsonNode value = requiredField(body, field);

		if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw invalidResponse();
		}

		return value.longValue();
	}

	private String requiredText(JsonNode body, String field) {
		JsonNode value = requiredField(body, field);

		if (!value.isString() || value.asString().isBlank()) {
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