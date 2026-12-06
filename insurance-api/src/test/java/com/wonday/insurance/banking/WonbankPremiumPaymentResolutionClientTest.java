package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankPremiumPaymentException.Reason;
import com.wonday.insurance.banking.WonbankPremiumPaymentResolutionResponse.Status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험료 출금 시도 정리 클라이언트 단위 테스트")
class WonbankPremiumPaymentResolutionClientTest {

	private static final String PATH = "/api/internal/premium-payments/resolve";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String OTHER_REF = "66666666-6666-4666-8666-666666666666";

	private static final WonbankPremiumPaymentRequest REQUEST = new WonbankPremiumPaymentRequest(42L, 1L, "7",
		GRANT_REF, 11_600L, 1L);

	private static final String RETRY_ALLOWED = """
		{
		  "contractId": 42,
		  "installmentNumber": 1,
		  "attemptNumber": 1,
		  "status": "RETRY_ALLOWED",
		  "nextAttemptNumber": 2,
		  "payment": null
		}
		""";

	private static final String PAID = """
		{
		  "contractId": 42,
		  "installmentNumber": 1,
		  "attemptNumber": 1,
		  "status": "PAID",
		  "nextAttemptNumber": null,
		  "payment": {
		    "contractId": 42,
		    "installmentNumber": 1,
		    "transactionRef": "%s",
		    "sourceAccountRef": "%s",
		    "insurerAccountRef": "%s",
		    "amount": 11600,
		    "currency": "KRW",
		    "completedAt": "2026-12-06T10:00:00+09:00"
		  }
		}
		""".formatted(TRANSACTION_REF, ACCOUNT_REF, INSURER_REF);

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;
	private WonbankPremiumPaymentResolutionClient client;

	@BeforeEach
	void setUp() {
		objectMapper = JsonMapper.builder().build();

		client = new WonbankPremiumPaymentResolutionClient(http, objectMapper);
	}

	@Test
	@DisplayName("기존 요청 전체를 전송하고 정확히 다음 시도 번호를 받는다")
	void resolvesOriginalAttempt() {
		stubResponse(200, RETRY_ALLOWED);

		WonbankPremiumPaymentResolutionResponse response = resolve();

		assertThat(response.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(response.contractId()).isEqualTo(42L);
		assertThat(response.installmentNumber()).isEqualTo(1L);
		assertThat(response.attemptNumber()).isEqualTo(1L);
		assertThat(response.nextAttemptNumber()).isEqualTo(2L);
		assertThat(response.payment()).isNull();

		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), body.capture());

		JsonNode sent = objectMapper.readTree(body.getValue());

		assertThat(sent.get("contractId").longValue()).isEqualTo(42L);
		assertThat(sent.get("installmentNumber").longValue()).isEqualTo(1L);
		assertThat(sent.get("externalMemberId").asString()).isEqualTo("7");
		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT_REF);
		assertThat(sent.get("amount").longValue()).isEqualTo(11_600L);

		assertThat(sent.get("attemptNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("attemptNumber").longValue()).isEqualTo(1L);

		assertThat(sent.get("newGrantRef")).isNull();

		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("기존 성공 거래를 반환하면 납부 완료 결과로 읽는다")
	void readsExistingSuccessfulPayment() {
		stubResponse(200, PAID);

		WonbankPremiumPaymentResolutionResponse response = resolve();

		assertThat(response.status()).isEqualTo(Status.PAID);
		assertThat(response.nextAttemptNumber()).isNull();
		assertThat(response.payment()).isNotNull();
		assertThat(response.payment().transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(response.payment().sourceAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.payment().amount()).isEqualTo(11_600L);
	}

	@Test
	@DisplayName("기존 성공 거래의 보험사 운영 계좌가 현재와 달라도 받아들인다")
	void acceptsOriginalInsurerAccount() {
		stubResponse(200, PAID.replace(INSURER_REF, OTHER_REF));

		assertThat(resolve().payment().insurerAccountRef()).isEqualTo(OTHER_REF);
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("응답의 계약·회차·이전 시도·성공 금액·출금 계좌가 다르면 거절한다")
	void rejectsMismatchedResponse(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> mismatchedResponses() {
		return Stream.of(Arguments.of(RETRY_ALLOWED.replace("\"contractId\": 42", "\"contractId\": 43")),
			Arguments.of(RETRY_ALLOWED.replace("\"installmentNumber\": 1", "\"installmentNumber\": 2")), Arguments.of(
				RETRY_ALLOWED.replace("\"attemptNumber\": 1", "\"attemptNumber\": 2")
					.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": 3")),
			Arguments.of(PAID.replace("\"amount\": 11600", "\"amount\": 11601")),
			Arguments.of(PAID.replace(ACCOUNT_REF, OTHER_REF)));
	}

	@ParameterizedTest
	@ValueSource(strings = {"null", "0", "1", "3", "-1", "2.0", "\"2\"", "9223372036854775808"})
	@DisplayName("다음 번호가 정확한 양의 정수 2번이 아니면 재시도를 허용하지 않는다")
	void rejectsInvalidNextAttemptNumber(String token) {
		stubResponse(200, RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": " + token));

		assertInvalidResponse();
	}

	@ParameterizedTest
	@MethodSource("invalidResponses")
	@DisplayName("잘못된 JSON과 누락 필드 및 모순된 정리 응답은 거절한다")
	void rejectsInvalidResponse(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of(""), Arguments.of("{"), Arguments.of("null"), Arguments.of("[]"),
			Arguments.of(RETRY_ALLOWED + "{}"),
			Arguments.of(RETRY_ALLOWED.replace("\"contractId\": 42", "\"contractId\": 42, \"contractId\": 42")),
			Arguments.of(RETRY_ALLOWED.replace("\"attemptNumber\": 1", "\"attemptNumber\": \"1\"")),
			Arguments.of(RETRY_ALLOWED.replace("\"attemptNumber\": 1", "\"attemptNumber\": 1.0")),
			Arguments.of(RETRY_ALLOWED.replace("\"nextAttemptNumber\"", "\"unusedNextAttemptNumber\"")),
			Arguments.of(RETRY_ALLOWED.replace("\"payment\"", "\"unusedPayment\"")),
			Arguments.of(RETRY_ALLOWED.replace("\"RETRY_ALLOWED\"", "\"UNKNOWN\"")),
			Arguments.of(RETRY_ALLOWED.replace("\"payment\": null", "\"payment\": {}")),
			Arguments.of(PAID.replace("\"nextAttemptNumber\": null", "\"nextAttemptNumber\": 2")),
			Arguments.of(PAID.replace("\"amount\": 11600", "\"amount\": 11600.75")),
			Arguments.of(PAID.replace("\"currency\": \"KRW\"", "\"currency\": \"USD\"")),
			Arguments.of(PAID.replace("2026-12-06T10:00:00+09:00", "2026-12-06T10:00:00.123456789+09:00")));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("정리 API 오류는 종류를 구분하고 재시도 허용으로 취급하지 않는다")
	void mapsRejectedResponse(int status, String code, Reason reason) {
		stubResponse(status, """
			{"code":"%s","message":"원본 오류 메시지"}
			""".formatted(code));

		assertThatThrownBy(this::resolve).isInstanceOfSatisfying(WonbankPremiumPaymentException.class, exception -> {
			assertThat(exception.getReason()).isEqualTo(reason);
			assertThat(exception.getMessage()).doesNotContain("원본 오류 메시지");
		});

		verify(http, times(1)).post(eq(PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(401, "INVALID_SERVICE_TOKEN", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "PREMIUM_PAYMENT_NOT_AUTHORIZED", Reason.NOT_AUTHORIZED),
			Arguments.of(400, "INVALID_REQUEST", Reason.INVALID_REQUEST),
			Arguments.of(409, "PREMIUM_PAYMENT_CONFLICT", Reason.CONFLICT),
			Arguments.of(409, "UNKNOWN_CODE", Reason.UNAVAILABLE));
	}

	@ParameterizedTest
	@ValueSource(ints = {201, 302, 404, 429, 500, 503})
	@DisplayName("예상하지 않은 HTTP 상태는 재시도 허용으로 처리하지 않는다")
	void rejectsUnexpectedHttpStatus(int status) {
		stubResponse(status, "not-json");

		assertThatThrownBy(this::resolve).isInstanceOfSatisfying(WonbankPremiumPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("잘못된 오류 JSON은 응답 검증 실패로 처리한다")
	void rejectsMalformedErrorBody() {
		stubResponse(409, "{");

		assertInvalidResponse();
	}

	@Test
	@DisplayName("시간 초과를 전달하고 정리 요청을 즉시 반복하지 않는다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException failure = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(failure);

		assertThatThrownBy(this::resolve).isSameAs(failure);

		verify(http, times(1)).post(eq(PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("잘못된 출금 계좌 스냅샷은 원격 호출 전에 거절한다")
	void rejectsInvalidExpectedAccount() {
		assertThatThrownBy(() -> client.resolve(REQUEST, "invalid")).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("응답 문자열 표현에 금융 참조값을 노출하지 않는다")
	void redactsResponse() {
		stubResponse(200, PAID);

		assertThat(resolve().toString()).isEqualTo("WonbankPremiumPaymentResolutionResponse[REDACTED]");
	}

	private WonbankPremiumPaymentResolutionResponse resolve() {
		return client.resolve(REQUEST, ACCOUNT_REF);
	}

	private void stubResponse(int status, String payload) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, payload));
	}

	private void assertInvalidResponse() {
		assertThatThrownBy(this::resolve).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}
}