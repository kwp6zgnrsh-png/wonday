package com.wonday.farm.banking.salary.client;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

/* kwp6zgnrsh */
@Component
public class WonbankSalaryPaymentClient {

	private static final String PAYMENT_PATH = "/api/internal/salary-payments";

	private static final String QUERY_PATH = "/api/internal/transactions/salary-payments/";

	private final WonbankHttpClient http;
	private final ObjectMapper objectMapper;
	private final ObjectReader responseReader;

	public WonbankSalaryPaymentClient(WonbankHttpClient http, ObjectMapper objectMapper) {
		this.http = http;
		this.objectMapper = objectMapper;
		this.responseReader = objectMapper.reader()
			.with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankSalaryPaymentResult pay(WonbankSalaryPaymentRequest request, String expectedEmployerAccountRef,
		String expectedWorkerAccountRef) {
		Objects.requireNonNull(request, "급여 지급 요청이 필요합니다.");

		validateExpected(request.workAssignmentId(), request.amount(), expectedEmployerAccountRef,
			expectedWorkerAccountRef);

		WonbankHttpResponse response = http.post(PAYMENT_PATH, encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response, true);
		}

		JsonNode body = readObject(response.body());

		if (requiredLong(body, "workAssignmentId") != request.workAssignmentId()) {
			throw invalidResponse();
		}

		return readResult(body, request.workAssignmentId(), request.amount(), expectedEmployerAccountRef,
			expectedWorkerAccountRef, "employerAccountRef", "workerAccountRef");
	}

	@Transactional(propagation = Propagation.NEVER)
	public Optional<WonbankSalaryPaymentResult> find(long workAssignmentId, long expectedAmount,
		String expectedEmployerAccountRef, String expectedWorkerAccountRef) {
		validateExpected(workAssignmentId, expectedAmount, expectedEmployerAccountRef, expectedWorkerAccountRef);

		WonbankHttpResponse response = http.get(QUERY_PATH + workAssignmentId);

		if (response.statusCode() == 404) {
			JsonNode body = readObject(response.body());

			if (!"TRANSACTION_NOT_FOUND".equals(requiredText(body, "code"))) {
				throw invalidResponse();
			}

			return Optional.empty();
		}

		if (response.statusCode() != 200) {
			throw rejected(response, false);
		}

		JsonNode body = readObject(response.body());

		if (!"SALARY".equals(requiredText(body, "transactionType")) || !("salary:" + workAssignmentId).equals(
			requiredText(body, "businessReference"))) {
			throw invalidResponse();
		}

		// 완료가 확인된 결과만 지급 완료 정보로 반환한다.
		// 그 외 응답을 미발견이나 지급 실패로 바꾸지 않는다.
		if (!"SUCCEEDED".equals(requiredText(body, "status"))) {
			throw new WonbankSalaryPaymentException(Reason.UNAVAILABLE);
		}

		JsonNode failureCode = body.get("failureCode");

		if (failureCode == null || !failureCode.isNull()) {
			throw invalidResponse();
		}

		OffsetDateTime requestedAt = requiredTime(body, "requestedAt");

		WonbankSalaryPaymentResult result = readResult(body, workAssignmentId, expectedAmount,
			expectedEmployerAccountRef, expectedWorkerAccountRef, "sourceAccountRef", "destinationAccountRef");

		if (result.completedAt().toInstant().isBefore(requestedAt.toInstant())) {
			throw invalidResponse();
		}

		return Optional.of(result);
	}

	@Transactional(propagation = Propagation.NEVER)
	public WonbankSalaryPaymentResolution resolve(WonbankSalaryPaymentRequest request,
		String expectedEmployerAccountRef, String expectedWorkerAccountRef) {
		Objects.requireNonNull(request, "기존 급여 지급 요청이 필요합니다.");

		validateExpected(request.workAssignmentId(), request.amount(), expectedEmployerAccountRef,
			expectedWorkerAccountRef);

		WonbankHttpResponse response = http.post("/api/internal/salary-payments/resolve", encode(request));

		if (response.statusCode() != 200) {
			throw rejected(response, true);
		}

		JsonNode body = readObject(response.body());

		if (requiredLong(body, "workAssignmentId") != request.workAssignmentId()
			|| requiredLong(body, "attemptNumber") != request.attemptNumber()) {
			throw invalidResponse();
		}

		String status = requiredText(body, "status");

		JsonNode nextAttemptNumber = body.get("nextAttemptNumber");
		JsonNode payment = body.get("payment");

		// 누락된 필드와 명시적인 null을 구분한다.
		if (nextAttemptNumber == null || payment == null) {
			throw invalidResponse();
		}

		if ("PAID".equals(status)) {
			if (!nextAttemptNumber.isNull() || !payment.isObject()
				|| requiredLong(payment, "workAssignmentId") != request.workAssignmentId()) {
				throw invalidResponse();
			}

			WonbankSalaryPaymentResult result = readResult(payment, request.workAssignmentId(), request.amount(),
				expectedEmployerAccountRef, expectedWorkerAccountRef, "employerAccountRef", "workerAccountRef");

			return new WonbankSalaryPaymentResolution(request.workAssignmentId(), request.attemptNumber(),
				WonbankSalaryPaymentResolution.Status.PAID, null, result);
		}

		if ("RETRY_ALLOWED".equals(status)) {
			if (!payment.isNull() || request.attemptNumber() == Long.MAX_VALUE) {
				throw invalidResponse();
			}

			long next = requiredLong(body, "nextAttemptNumber");

			if (next != request.attemptNumber() + 1L) {
				throw invalidResponse();
			}

			return new WonbankSalaryPaymentResolution(request.workAssignmentId(), request.attemptNumber(),
				WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED, next, null);
		}

		throw invalidResponse();
	}

	private WonbankSalaryPaymentResult readResult(JsonNode body, long workAssignmentId, long expectedAmount,
		String expectedEmployerAccountRef, String expectedWorkerAccountRef, String employerAccountField,
		String workerAccountField) {
		String transactionRef = responseUuid(requiredText(body, "transactionRef"));

		String employerAccountRef = responseUuid(requiredText(body, employerAccountField));

		String workerAccountRef = responseUuid(requiredText(body, workerAccountField));

		long amount = requiredLong(body, "amount");
		String currency = requiredText(body, "currency");

		if (amount != expectedAmount || !"KRW".equals(currency) || !employerAccountRef.equals(
			normalizeUuid(expectedEmployerAccountRef)) || !workerAccountRef.equals(
			normalizeUuid(expectedWorkerAccountRef))) {
			throw invalidResponse();
		}

		return new WonbankSalaryPaymentResult(workAssignmentId, transactionRef, employerAccountRef, workerAccountRef,
			amount, currency, requiredTime(body, "completedAt"));
	}

	private void validateExpected(long workAssignmentId, long amount, String employerAccountRef,
		String workerAccountRef) {
		if (workAssignmentId <= 0 || amount <= 0) {
			throw new IllegalArgumentException("근로배정 ID와 급여 금액은 양수여야 합니다.");
		}

		String employer = normalizeUuid(employerAccountRef);
		String worker = normalizeUuid(workerAccountRef);

		if (employer.equals(worker)) {
			throw new IllegalArgumentException("급여 출금 계좌와 수령 계좌는 서로 달라야 합니다.");
		}
	}

	private String encode(WonbankSalaryPaymentRequest request) {
		try {
			return objectMapper.writeValueAsString(request);
		} catch (JacksonException exception) {
			throw new IllegalStateException("급여 지급 요청을 구성하지 못했습니다.");
		}
	}

	private WonbankSalaryPaymentException rejected(WonbankHttpResponse response, boolean payment) {
		int status = response.statusCode();

		if (status == 401) {
			return new WonbankSalaryPaymentException(Reason.AUTHENTICATION_FAILED);
		}

		if (status == 400 || status == 403 || status == 409) {
			JsonNode body = readObject(response.body());
			String code = requiredText(body, "code");

			if (status == 400 && "INVALID_REQUEST".equals(code)) {
				return new WonbankSalaryPaymentException(Reason.INVALID_REQUEST);
			}

			if (status == 403) {
				if (payment && "SALARY_PAYMENT_NOT_AUTHORIZED".equals(code)) {
					return new WonbankSalaryPaymentException(Reason.NOT_AUTHORIZED);
				}

				return new WonbankSalaryPaymentException(Reason.AUTHENTICATION_FAILED);
			}

			if (payment && status == 409 && "SALARY_PAYMENT_ATTEMPT_BLOCKED".equals(code)) {
				return new WonbankSalaryPaymentException(Reason.ATTEMPT_BLOCKED);
			}

			if (payment && status == 409 && "SALARY_PAYMENT_CONFLICT".equals(code)) {
				return new WonbankSalaryPaymentException(Reason.CONFLICT);
			}
		}

		return new WonbankSalaryPaymentException(Reason.UNAVAILABLE);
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

	private long requiredLong(JsonNode body, String field) {
		JsonNode value = body.get(field);

		if (value == null || !value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() <= 0) {
			throw invalidResponse();
		}

		return value.longValue();
	}

	private OffsetDateTime requiredTime(JsonNode body, String field) {
		try {
			OffsetDateTime value = OffsetDateTime.parse(requiredText(body, field));

			LocalDateTime utc = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

			if (utc.getYear() < 1000 || utc.getYear() > 9999 || utc.getNano() % 1000 != 0) {
				throw invalidResponse();
			}

			return value;
		} catch (DateTimeException exception) {
			throw invalidResponse();
		}
	}

	private String responseUuid(String value) {
		try {
			return normalizeUuid(value);
		} catch (IllegalArgumentException exception) {
			throw invalidResponse();
		}
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("계좌 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private WonbankCommunicationException invalidResponse() {
		return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
	}
}