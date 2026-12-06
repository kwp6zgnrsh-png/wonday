package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankPremiumPaymentException.Reason;
import com.wonday.insurance.banking.WonbankPremiumTransactionResponse.Status;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험료 거래 결과 조회 클라이언트 단위 테스트")
class WonbankPremiumTransactionQueryClientTest {

	private static final String PATH =
		"/api/internal/transactions/premium-payments" + "?contractId=42&installmentNumber=1";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String TRANSACTION_REF = "44444444-4444-4444-8444-444444444444";

	private static final String INSURER_REF = "55555555-5555-4555-8555-555555555555";

	private static final String OTHER_REF = "66666666-6666-4666-8666-666666666666";

	private static final String REQUESTED_AT = "2026-12-06T10:00:00.123456+09:00";

	private static final String COMPLETED_AT = "2026-12-06T10:00:01.123456+09:00";

	private static final String SUCCESS = """
		{
		  "transactionRef": "%s",
		  "transactionType": "PREMIUM",
		  "businessReference": "premium:42:1",
		  "sourceAccountRef": "%s",
		  "destinationAccountRef": "%s",
		  "amount": 11600,
		  "currency": "KRW",
		  "status": "SUCCEEDED",
		  "failureCode": null,
		  "requestedAt": "%s",
		  "completedAt": "%s"
		}
		""".formatted(TRANSACTION_REF, ACCOUNT_REF, INSURER_REF, REQUESTED_AT, COMPLETED_AT);

	@Mock
	private WonbankHttpClient http;

	private WonbankPremiumTransactionQueryClient client;

	@BeforeEach
	void setUp() {
		client = new WonbankPremiumTransactionQueryClient(http, new ObjectMapper());
	}

	@Test
	@DisplayName("계약과 회차로 조회하고 일치하는 성공 거래를 반환한다")
	void findsSucceededTransaction() {
		stubResponse(200, SUCCESS);

		WonbankPremiumTransactionResponse response = find().orElseThrow();

		assertThat(response.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(response.transactionType()).isEqualTo("PREMIUM");
		assertThat(response.businessReference()).isEqualTo("premium:42:1");
		assertThat(response.sourceAccountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.destinationAccountRef()).isEqualTo(INSURER_REF);
		assertThat(response.amount()).isEqualTo(11_600L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.status()).isEqualTo(Status.SUCCEEDED);

		verify(http).get(PATH);
		verifyNoMoreInteractions(http);
	}

	@ParameterizedTest
	@EnumSource(Status.class)
	@DisplayName("원뱅킹 거래 상태를 임의로 성공이나 실패로 바꾸지 않는다")
	void preservesTransactionStatus(Status status) {
		String payload = SUCCESS.replace("\"status\": \"SUCCEEDED\"", "\"status\": \"" + status.name() + "\"");

		if (status == Status.REQUESTED || status == Status.PROCESSING) {
			payload = payload.replace("\"completedAt\": \"" + COMPLETED_AT + "\"", "\"completedAt\": null");
		}

		if (status == Status.FAILED) {
			payload = payload.replace("\"failureCode\": null", "\"failureCode\": \"INSUFFICIENT_FUNDS\"");
		}

		stubResponse(200, payload);

		WonbankPremiumTransactionResponse response = find().orElseThrow();

		assertThat(response.status()).isEqualTo(status);

		if (status == Status.REQUESTED || status == Status.PROCESSING) {
			assertThat(response.completedAt()).isNull();
		}

		if (status == Status.FAILED) {
			assertThat(response.failureCode()).isEqualTo("INSUFFICIENT_FUNDS");
		}
	}

	@Test
	@DisplayName("알려진 거래 미발견 응답만 빈 결과로 반환한다")
	void returnsEmptyForKnownNotFound() {
		stubResponse(404, """
			{
			  "code": "TRANSACTION_NOT_FOUND",
			  "message": "현재 조회 가능한 거래 기록이 없습니다."
			}
			""");

		assertThat(find()).isEmpty();

		verify(http, times(1)).get(PATH);
	}

	@Test
	@DisplayName("다른 404는 거래 미발견으로 처리하지 않는다")
	void rejectsUnknownNotFound() {
		stubResponse(404, """
			{
			  "code": "UNKNOWN_ENDPOINT",
			  "message": "찾을 수 없습니다."
			}
			""");

		assertPaymentFailure(Reason.UNAVAILABLE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", "{", "{}", "null", "[]"})
	@DisplayName("잘못된 404 응답은 빈 결과로 처리하지 않는다")
	void rejectsMalformedNotFound(String payload) {
		stubResponse(404, payload);

		assertInvalidResponse();
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("업무 키·금액·출금 계좌가 스냅샷과 다른 거래를 거절한다")
	void rejectsMismatchedTransaction(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> mismatchedResponses() {
		return Stream.of(Arguments.of(SUCCESS.replace("premium:42:1", "premium:43:1")),
			Arguments.of(SUCCESS.replace("premium:42:1", "premium:42:2")),
			Arguments.of(replaceField("amount", "11600", "11601")),
			Arguments.of(SUCCESS.replace(ACCOUNT_REF, OTHER_REF)));
	}

	@Test
	@DisplayName("조회된 과거 보험사 계좌는 현재 설정과 무관하게 반환한다")
	void acceptsOriginalDestinationAccount() {
		stubResponse(200, SUCCESS.replace(INSURER_REF, OTHER_REF));

		assertThat(find().orElseThrow().destinationAccountRef()).isEqualTo(OTHER_REF);
	}

	@ParameterizedTest
	@MethodSource("invalidResponses")
	@DisplayName("잘못된 성공 응답을 유효한 거래로 인정하지 않는다")
	void rejectsInvalidResponse(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of(""), Arguments.of("{"), Arguments.of("null"), Arguments.of("[]"),
			Arguments.of(SUCCESS + "{}"), Arguments.of(replaceField("amount", "11600", "11600, \"amount\": 11600")),
			Arguments.of(replaceField("amount", "11600", "\"11600\"")),
			Arguments.of(replaceField("amount", "11600", "11600.75")),
			Arguments.of(replaceField("amount", "11600", "0")),
			Arguments.of(replaceField("amount", "11600", "9223372036854775808")),
			Arguments.of(replaceField("transactionType", "\"PREMIUM\"", "\"SALARY\"")),
			Arguments.of(replaceField("currency", "\"KRW\"", "\"USD\"")),
			Arguments.of(replaceField("status", "\"SUCCEEDED\"", "\"UNKNOWN\"")),
			Arguments.of(SUCCESS.replace(TRANSACTION_REF, "invalid")),
			Arguments.of(SUCCESS.replace(INSURER_REF, "invalid")),
			Arguments.of(SUCCESS.replace("\"failureCode\"", "\"unusedFailure\"")),
			Arguments.of(SUCCESS.replace("\"completedAt\"", "\"unusedCompletion\"")),
			Arguments.of(SUCCESS.replace(REQUESTED_AT, "invalid")),
			Arguments.of(SUCCESS.replace(COMPLETED_AT, "2026-12-06T10:00:01.123456789+09:00")),
			Arguments.of(replaceField("completedAt", "\"" + COMPLETED_AT + "\"", "null")),
			Arguments.of(replaceField("failureCode", "null", "\"INSUFFICIENT_FUNDS\"")),
			Arguments.of(replaceField("status", "\"SUCCEEDED\"", "\"PROCESSING\"")));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("조회 인증과 요청 오류를 구분한다")
	void mapsRejectedResponse(int status, String code, Reason expectedReason) {
		stubResponse(status, """
			{
			  "code": "%s",
			  "message": "원본 오류 메시지"
			}
			""".formatted(code));

		assertPaymentFailure(expectedReason);
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(403, "ACCESS_DENIED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(400, "INVALID_REQUEST", Reason.INVALID_REQUEST),
			Arguments.of(403, "UNKNOWN_CODE", Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("401은 본문이 없어도 서버 인증 오류로 처리한다")
	void rejectsUnauthorizedWithoutBody() {
		stubResponse(401, "");

		assertPaymentFailure(Reason.AUTHENTICATION_FAILED);
	}

	@ParameterizedTest
	@ValueSource(ints = {201, 302, 409, 429, 500, 503})
	@DisplayName("예상하지 않은 응답을 거래 미발견으로 처리하지 않는다")
	void rejectsUnexpectedStatus(int status) {
		stubResponse(status, "not-json");

		assertPaymentFailure(Reason.UNAVAILABLE);
	}

	@Test
	@DisplayName("시간 초과를 전달하고 자동 재시도하지 않는다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException failure = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.get(PATH)).thenThrow(failure);

		assertThatThrownBy(this::find).isSameAs(failure);

		verify(http, times(1)).get(PATH);
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("잘못된 출금 계좌 스냅샷은 HTTP 호출 전에 거절한다")
	void rejectsInvalidExpectedAccount() {
		assertThatThrownBy(() -> client.find(request(), "invalid")).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("거래 응답 문자열에 참조값을 노출하지 않는다")
	void redactsResponse() {
		stubResponse(200, SUCCESS);

		assertThat(find().orElseThrow().toString()).isEqualTo("WonbankPremiumTransactionResponse[REDACTED]");
	}

	private Optional<WonbankPremiumTransactionResponse> find() {
		return client.find(request(), ACCOUNT_REF);
	}

	private WonbankPremiumPaymentRequest request() {
		return new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT_REF, 11_600L);
	}

	private void stubResponse(int status, String payload) {
		when(http.get(PATH)).thenReturn(new WonbankHttpResponse(status, payload));
	}

	private void assertInvalidResponse() {
		assertThatThrownBy(this::find).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	private void assertPaymentFailure(Reason expectedReason) {
		assertThatThrownBy(this::find).isInstanceOfSatisfying(WonbankPremiumPaymentException.class, exception -> {
			assertThat(exception.getReason()).isEqualTo(expectedReason);
			assertThat(exception.getMessage()).doesNotContain("원본 오류 메시지");
		});
	}

	private static String replaceField(String field, String originalToken, String replacementToken) {
		String original = "\"" + field + "\": " + originalToken;

		assertThat(SUCCESS).contains(original);

		return SUCCESS.replace(original, "\"" + field + "\": " + replacementToken);
	}
}