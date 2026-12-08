package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentException.Reason;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse.Status;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankPremiumTransactionQueryClient {

	private final WonbankHttpClient http;
	private final ObjectReader responseReader;

	WonbankPremiumTransactionQueryClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public Optional<WonbankPremiumTransactionResponse> find(WonbankPremiumPaymentRequest request,
		String expectedSourceAccountRef) {
		Objects.requireNonNull(request, "확인할 보험료 수납 요청이 필요합니다.");

		String sourceAccountRef = WonbankPremiumPaymentRequest.canonicalUuid(expectedSourceAccountRef);

		String path = "/api/internal/transactions/premium-payments" + "?contractId=" + request.contractId()
			+ "&installmentNumber=" + request.installmentNumber();

		WonbankHttpResponse response = http.get(path);

		if (response.statusCode() == 404) {
			JsonNode body = readObject(response.body());

			if ("TRANSACTION_NOT_FOUND".equals(requiredText(body, "code"))) {
				return Optional.empty();
			}

			throw failure(Reason.UNAVAILABLE);
		}

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankPremiumTransactionResponse transaction = readSuccess(response.body());

		validateMatches(request, sourceAccountRef, transaction);

		return Optional.of(transaction);
	}

	private WonbankPremiumTransactionResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			return new WonbankPremiumTransactionResponse(requiredText(body, "transactionRef"),
				requiredText(body, "transactionType"), requiredText(body, "businessReference"),
				requiredText(body, "sourceAccountRef"), requiredText(body, "destinationAccountRef"),
				positiveLong(body, "amount"), requiredText(body, "currency"),
				Status.valueOf(requiredText(body, "status")), nullableText(body, "failureCode"),
				OffsetDateTime.parse(requiredText(body, "requestedAt")), nullableTime(body, "completedAt"), PremiumPaymentAmounts.readHoney(body));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private void validateMatches(WonbankPremiumPaymentRequest request, String expectedSourceAccountRef,
		WonbankPremiumTransactionResponse response) {
		String expectedBusinessReference = "premium:" + request.contractId() + ":" + request.installmentNumber();

		if (!response.businessReference().equals(expectedBusinessReference) || response.amount() != request.amount() || response.honeyAmount() != request.honeyAmount()
			|| !response.sourceAccountRef().equals(expectedSourceAccountRef)) {
			throw invalidResponse();
		}
	}

	private WonbankPremiumPaymentException rejected(WonbankHttpResponse response) {
		int status = response.statusCode();

		if (status == 401) {
			return failure(Reason.AUTHENTICATION_FAILED);
		}

		if (status != 400 && status != 403) {
			return failure(Reason.UNAVAILABLE);
		}

		JsonNode body = readObject(response.body());
		String code = requiredText(body, "code");

		if (status == 403 && ("ACCESS_DENIED".equals(code) || "SERVICE_ACCESS_DENIED".equals(code))) {
			return failure(Reason.AUTHENTICATION_FAILED);
		}

		if (status == 400 && "INVALID_REQUEST".equals(code)) {
			return failure(Reason.INVALID_REQUEST);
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

	private String requiredText(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isString() || value.asString().isBlank()) {
			throw invalidResponse();
		}

		return value.asString();
	}

	@Nullable
	private String nullableText(JsonNode body, String field) {
		JsonNode value = body.get(field);

		// 필드 누락과 명시적인 null을 구분한다.
		if (value == null) {
			throw invalidResponse();
		}

		if (value.isNull()) {
			return null;
		}

		if (!value.isString() || value.asString().isBlank()) {
			throw invalidResponse();
		}

		return value.asString();
	}

	@Nullable
	private OffsetDateTime nullableTime(JsonNode body, String field) {
		String value = nullableText(body, field);

		return value == null ? null : OffsetDateTime.parse(value);
	}

	private long positiveLong(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw invalidResponse();
		}

		return value.longValue();
	}

	private WonbankPremiumPaymentException failure(Reason reason) {
		return new WonbankPremiumPaymentException(reason);
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}