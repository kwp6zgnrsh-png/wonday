package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutException.Reason;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionResponse.Status;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankClaimPayoutTransactionQueryClient {

	private final WonbankHttpClient http;
	private final ObjectReader responseReader;

	WonbankClaimPayoutTransactionQueryClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public Optional<WonbankClaimPayoutTransactionResponse> find(WonbankClaimPayoutRequest request,
		String expectedDestinationAccountRef) {
		Objects.requireNonNull(request, "확인할 보험금 지급 요청이 필요합니다.");

		String destinationAccountRef = WonbankClaimPayoutRequest.canonicalUuid(expectedDestinationAccountRef);

		String path = "/api/internal/transactions/claim-payouts/" + request.payoutId();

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

		WonbankClaimPayoutTransactionResponse transaction = readSuccess(response.body());

		validateMatches(request, destinationAccountRef, transaction);

		return Optional.of(transaction);
	}

	private WonbankClaimPayoutTransactionResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			return new WonbankClaimPayoutTransactionResponse(requiredText(body, "transactionRef"),
				requiredText(body, "transactionType"), requiredText(body, "businessReference"),
				requiredText(body, "sourceAccountRef"), requiredText(body, "destinationAccountRef"),
				positiveLong(body, "amount"), requiredText(body, "currency"),
				Status.valueOf(requiredText(body, "status")), nullableText(body, "failureCode"),
				OffsetDateTime.parse(requiredText(body, "requestedAt")), nullableTime(body, "completedAt"));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private void validateMatches(WonbankClaimPayoutRequest request, String expectedDestinationAccountRef,
		WonbankClaimPayoutTransactionResponse response) {
		String expectedBusinessReference = "claim-payout:" + request.payoutId();

		if (!response.businessReference().equals(expectedBusinessReference) || response.amount() != request.amount()
			|| !response.destinationAccountRef().equals(expectedDestinationAccountRef)) {

			throw invalidResponse();
		}
	}

	private WonbankClaimPayoutException rejected(WonbankHttpResponse response) {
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

		// 필드 누락은 오류이며 명시적인 null만 허용한다.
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

	private WonbankClaimPayoutException failure(Reason reason) {
		return new WonbankClaimPayoutException(reason);
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}