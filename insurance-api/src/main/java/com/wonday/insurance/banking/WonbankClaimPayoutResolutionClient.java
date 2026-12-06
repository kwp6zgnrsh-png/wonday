package com.wonday.insurance.banking;

import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutException.Reason;
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionResponse.Status;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankClaimPayoutResolutionClient {

	private static final String PATH = "/api/internal/claim-payouts/resolve";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	WonbankClaimPayoutResolutionClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankClaimPayoutResolutionResponse resolve(WonbankClaimPayoutRequest request,
		String expectedDestinationAccountRef) {
		Objects.requireNonNull(request, "정리할 기존 보험금 지급 요청이 필요합니다.");

		String destinationAccountRef = WonbankClaimPayoutRequest.canonicalUuid(expectedDestinationAccountRef);

		WonbankHttpResponse response = http.post(PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response);
		}

		WonbankClaimPayoutResolutionResponse result = readSuccess(response.body());

		validateMatches(request, destinationAccountRef, result);

		return result;
	}

	private String encode(WonbankClaimPayoutRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("보험금 지급 시도 정리 요청을 구성하지 못했습니다.", exception);
		}
	}

	private WonbankClaimPayoutResolutionResponse readSuccess(String payload) {
		JsonNode body = readObject(payload);

		try {
			long payoutId = positiveLong(body, "payoutId");
			long attemptNumber = positiveLong(body, "attemptNumber");

			Status status = Status.valueOf(requiredText(body, "status"));

			JsonNode nextNode = requiredField(body, "nextAttemptNumber");
			JsonNode paymentNode = requiredField(body, "payment");

			Long nextAttemptNumber = nextNode.isNull() ? null : Long.valueOf(positiveLong(body, "nextAttemptNumber"));

			WonbankClaimPayoutResponse payment = paymentNode.isNull() ? null : readPayment(paymentNode);

			return new WonbankClaimPayoutResolutionResponse(payoutId, attemptNumber, status, nextAttemptNumber,
				payment);
		} catch (DateTimeException | IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private WonbankClaimPayoutResponse readPayment(JsonNode body) {
		if (!body.isObject()) {
			throw invalidResponse();
		}

		return new WonbankClaimPayoutResponse(positiveLong(body, "payoutId"), requiredText(body, "transactionRef"),
			requiredText(body, "insurerAccountRef"), requiredText(body, "destinationAccountRef"),
			positiveLong(body, "amount"), requiredText(body, "currency"),
			OffsetDateTime.parse(requiredText(body, "completedAt")));
	}

	private void validateMatches(WonbankClaimPayoutRequest request, String expectedDestinationAccountRef,
		WonbankClaimPayoutResolutionResponse response) {
		if (response.payoutId() != request.payoutId() || response.attemptNumber() != request.attemptNumber()) {

			throw invalidResponse();
		}

		if (response.status() == Status.PAID) {
			WonbankClaimPayoutResponse payment = response.payment();

			if (payment == null || payment.amount() != request.amount() || !payment.destinationAccountRef()
				.equals(expectedDestinationAccountRef)) {

				throw invalidResponse();
			}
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

	private WonbankClaimPayoutException failure(Reason reason) {
		return new WonbankClaimPayoutException(reason);
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}