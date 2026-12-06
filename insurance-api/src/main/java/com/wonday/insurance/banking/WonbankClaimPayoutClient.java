package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutException.Reason;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankClaimPayoutClient {

	private static final String PATH = "/api/internal/claim-payouts";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankClaimPayoutClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankClaimPayoutResponse pay(WonbankClaimPayoutRequest request, String expectedDestinationAccountRef) {
		Objects.requireNonNull(request, "보험금 지급 요청이 필요합니다.");

		String destinationAccountRef = WonbankClaimPayoutRequest.canonicalUuid(expectedDestinationAccountRef);

		WonbankHttpResponse response = http.post(PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankClaimPayoutResponse payment = readSuccess(response.body());

		validateMatches(request, destinationAccountRef, payment);

		return payment;
	}

	private String encode(WonbankClaimPayoutRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("보험금 지급 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankClaimPayoutResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			return new WonbankClaimPayoutResponse(positiveLong(body, "payoutId"), requiredText(body, "transactionRef"),
				requiredText(body, "insurerAccountRef"), requiredText(body, "destinationAccountRef"),
				positiveLong(body, "amount"), requiredText(body, "currency"),
				OffsetDateTime.parse(requiredText(body, "completedAt")));
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private void validateMatches(WonbankClaimPayoutRequest request, String expectedDestinationAccountRef,
		WonbankClaimPayoutResponse response) {
		if (response.payoutId() != request.payoutId() || response.amount() != request.amount()
			|| !response.destinationAccountRef().equals(expectedDestinationAccountRef)) {

			throw invalidResponse();
		}
	}

	private WonbankClaimPayoutException rejected(WonbankHttpResponse response) {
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

		if (status == 403 && "CLAIM_PAYOUT_NOT_AUTHORIZED".equals(code)) {

			return failure(Reason.NOT_AUTHORIZED);
		}

		if (status == 400 && "INVALID_REQUEST".equals(code)) {
			return failure(Reason.INVALID_REQUEST);
		}

		if (status == 409 && "CLAIM_PAYOUT_CONFLICT".equals(code)) {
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

	private WonbankClaimPayoutException failure(Reason reason) {
		return new WonbankClaimPayoutException(reason);
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}