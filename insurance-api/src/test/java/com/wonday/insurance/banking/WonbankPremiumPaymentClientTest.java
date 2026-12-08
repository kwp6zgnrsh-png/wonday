package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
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

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험료 수납 클라이언트 단위 테스트")
class WonbankPremiumPaymentClientTest {

	private static final String PATH = "/api/internal/premium-payments";

	private static final long CONTRACT_ID = 42L;
	private static final long INSTALLMENT = 1L;
	private static final long AMOUNT = 11_600L;

	private static final String MEMBER_ID = "7";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String OTHER_REF = "66666666-6666-4666-8666-666666666666";

	private static final String COMPLETED_AT = "2026-12-06T10:00:00.123456+09:00";

	private static final String SUCCESS = """
		{
		  "contractId": %d,
		  "installmentNumber": %d,
		  "transactionRef": "%s",
		  "sourceAccountRef": "%s",
		  "insurerAccountRef": "%s",
		  "amount": %d,
		  "currency": "KRW",
		  "completedAt": "%s"
		}
		""".formatted(CONTRACT_ID, INSTALLMENT, TRANSACTION_REF, ACCOUNT_REF, INSURER_REF, AMOUNT, COMPLETED_AT);

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;
	private WonbankPremiumPaymentClient client;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();
		client = new WonbankPremiumPaymentClient(http, objectMapper);
	}

	@Test
	@DisplayName("정수 금액과 업무 키를 전송하고 일치하는 수납 결과를 반환한다")
	void paysPremium() {
		stubResponse(200, SUCCESS);

		WonbankPremiumPaymentResponse response = client.pay(request(), ACCOUNT_REF);

		assertThat(response.contractId()).isEqualTo(CONTRACT_ID);
		assertThat(response.installmentNumber()).isEqualTo(INSTALLMENT);
		assertThat(response.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(response.sourceAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.insurerAccountRef()).isEqualTo(INSURER_REF);
		assertThat(response.amount()).isEqualTo(AMOUNT);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED_AT));

		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), body.capture());

		JsonNode sent = objectMapper.readTree(body.getValue());

		assertThat(sent.size()).isEqualTo(7);
		assertThat(sent.get("honeyAmount").isIntegralNumber()).isTrue();
		assertThat(sent.get("honeyAmount").longValue()).isZero();
		assertThat(sent.get("attemptNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("attemptNumber").longValue()).isEqualTo(1L);
		assertThat(sent.get("contractId").isIntegralNumber()).isTrue();
		assertThat(sent.get("contractId").longValue()).isEqualTo(CONTRACT_ID);
		assertThat(sent.get("installmentNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("installmentNumber").longValue()).isEqualTo(INSTALLMENT);
		assertThat(sent.get("amount").isIntegralNumber()).isTrue();
		assertThat(sent.get("amount").longValue()).isEqualTo(AMOUNT);
		assertThat(sent.get("externalMemberId").asString()).isEqualTo(MEMBER_ID);
		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT_REF);

		// 원뱅킹은 grantRef에서 출금 계좌를 찾는다.
		assertThat(sent.get("accountRef")).isNull();

		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("두 번째 출금 시도 번호를 JSON 정수로 전송한다")
	void transmitsSecondAttemptNumber() {
		stubResponse(200, SUCCESS);

		WonbankPremiumPaymentRequest secondAttempt =
			new WonbankPremiumPaymentRequest(
				CONTRACT_ID,
				INSTALLMENT,
				MEMBER_ID,
				GRANT_REF,
				AMOUNT,
				2L
			);

		client.pay(secondAttempt, ACCOUNT_REF);

		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), body.capture());

		JsonNode sent = objectMapper.readTree(body.getValue());

		assertThat(sent.get("attemptNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("attemptNumber").longValue()).isEqualTo(2L);
		assertThat(sent.get("contractId").longValue()).isEqualTo(CONTRACT_ID);
		assertThat(sent.get("installmentNumber").longValue()).isEqualTo(INSTALLMENT);
		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT_REF);

		verifyNoMoreInteractions(http);
	}
	
	@Test
	@DisplayName("과거 성공 응답의 보험사 계좌가 달라도 정상 결과로 읽는다")
	void acceptsOriginalInsurerAccountFromReplay() {
		stubResponse(200, SUCCESS.replace(INSURER_REF, OTHER_REF));

		WonbankPremiumPaymentResponse response = client.pay(request(), ACCOUNT_REF);

		assertThat(response.insurerAccountRef()).isEqualTo(OTHER_REF);
		assertThat(response.transactionRef()).isEqualTo(TRANSACTION_REF);
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("계약·회차·금액·출금 계좌가 요청 스냅샷과 다르면 거절한다")
	void rejectsMismatchedResponse(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> mismatchedResponses() {
		return Stream.of(Arguments.of(replaceField("contractId", "42", "43")),
			Arguments.of(replaceField("installmentNumber", "1", "2")),
			Arguments.of(replaceField("amount", "11600", "11601")),
			Arguments.of(SUCCESS.replace(ACCOUNT_REF, OTHER_REF)));
	}

	@ParameterizedTest
	@MethodSource("invalidResponses")
	@DisplayName("잘못된 성공 응답을 수납 완료로 인정하지 않는다")
	void rejectsInvalidResponse(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of(""), Arguments.of("{"), Arguments.of("null"), Arguments.of("[]"),
			Arguments.of(SUCCESS + "{}"), Arguments.of(replaceField("contractId", "42", "42, \"contractId\": 42")),
			Arguments.of(replaceField("contractId", "42", "\"42\"")),
			Arguments.of(replaceField("contractId", "42", "0")),
			Arguments.of(replaceField("amount", "11600", "11600.75")),
			Arguments.of(replaceField("amount", "11600", "11600.0")),
			Arguments.of(replaceField("amount", "11600", "\"11600\"")),
			Arguments.of(replaceField("amount", "11600", "9223372036854775808")),
			Arguments.of(replaceField("amount", "11600", "null")),
			Arguments.of(replaceField("installmentNumber", "1", "13")),
			Arguments.of(replaceField("currency", "\"KRW\"", "\"USD\"")),
			Arguments.of(SUCCESS.replace(TRANSACTION_REF, "invalid")),
			Arguments.of(SUCCESS.replace(INSURER_REF, "invalid")),
			Arguments.of(SUCCESS.replace(COMPLETED_AT, "invalid")),
			Arguments.of(SUCCESS.replace(COMPLETED_AT, "2026-12-06T10:00:00.123456789+09:00")),
			Arguments.of(SUCCESS.replace(COMPLETED_AT, "0999-12-31T00:00:00Z")),
			Arguments.of(SUCCESS.replace("\"completedAt\": \"" + COMPLETED_AT + "\"", "\"completedAt\": null")),
			Arguments.of(SUCCESS.replace("\"transactionRef\"", "\"unusedRef\"")));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("수납 오류의 종류를 구분하고 원문 오류 메시지는 노출하지 않는다")
	void mapsRejectedResponse(int status, String code, Reason expectedReason) {
		stubResponse(status, """
			{
			  "code": "%s",
			  "message": "원본 응답 메시지"
			}
			""".formatted(code));

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT_REF)).isInstanceOfSatisfying(
			WonbankPremiumPaymentException.class, exception -> {
				assertThat(exception.getReason()).isEqualTo(expectedReason);
				assertThat(exception.getMessage()).doesNotContain("원본 응답 메시지");
			});

		verify(http, times(1)).post(eq(PATH), anyString());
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
	@DisplayName("예상하지 않은 상태는 성공으로 처리하지 않는다")
	void rejectsUnexpectedStatus(int status) {
		stubResponse(status, "not-json");

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT_REF)).isInstanceOfSatisfying(
			WonbankPremiumPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("401 응답은 본문 형식과 무관하게 서버 인증 오류로 처리한다")
	void rejectsAuthenticationFailureWithoutParsingBody() {
		stubResponse(401, "");

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT_REF)).isInstanceOfSatisfying(
			WonbankPremiumPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.AUTHENTICATION_FAILED));
	}

	@Test
	@DisplayName("잘못된 오류 JSON은 응답 확인 실패로 처리한다")
	void rejectsMalformedErrorBody() {
		stubResponse(409, "{");

		assertInvalidResponse();
	}

	@Test
	@DisplayName("시간 초과를 전달하고 자동 재시도하지 않는다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException failure = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(failure);

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT_REF)).isSameAs(failure);

		verify(http, times(1)).post(eq(PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("출금 계좌 스냅샷이 잘못되면 HTTP 호출 전에 거절한다")
	void rejectsInvalidExpectedAccount() {
		assertThatThrownBy(() -> client.pay(request(), "invalid")).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("요청과 응답의 문자열 표현은 참조값을 숨긴다")
	void redactsReferences() {
		stubResponse(200, SUCCESS);

		WonbankPremiumPaymentResponse response = client.pay(request(), ACCOUNT_REF);

		assertThat(request().toString()).isEqualTo("WonbankPremiumPaymentRequest[REDACTED]");

		assertThat(response.toString()).isEqualTo("WonbankPremiumPaymentResponse[REDACTED]");
	}

	private void stubResponse(int status, String payload) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, payload));
	}

	private WonbankPremiumPaymentRequest request() {
		return new WonbankPremiumPaymentRequest(CONTRACT_ID, INSTALLMENT, MEMBER_ID, GRANT_REF, AMOUNT);
	}

	private void assertInvalidResponse() {
		assertThatThrownBy(() -> client.pay(request(), ACCOUNT_REF)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	private static String replaceField(String field, String originalToken, String replacementToken) {
		String original = "\"" + field + "\": " + originalToken;

		assertThat(SUCCESS).contains(original);

		return SUCCESS.replace(original, "\"" + field + "\": " + replacementToken);
	}
}