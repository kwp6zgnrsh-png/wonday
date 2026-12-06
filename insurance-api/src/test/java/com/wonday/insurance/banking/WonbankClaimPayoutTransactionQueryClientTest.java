package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankClaimPayoutException.Reason;
import com.wonday.insurance.banking.WonbankClaimPayoutTransactionResponse.Status;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험금 지급 결과 조회 클라이언트 단위 테스트")
class WonbankClaimPayoutTransactionQueryClientTest {

	private static final long PAYOUT_ID = 100L;

	private static final long AMOUNT = 28_460L;

	private static final String PATH = "/api/internal/transactions/claim-payouts/100";

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String TRANSACTION = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER = "44444444-4444-4444-8444-444444444444";

	private static final String OTHER_ACCOUNT = "55555555-5555-4555-8555-555555555555";

	private static final String COMPLETED_AT = "2026-12-06T12:00:01.123456+09:00";

	private static final String SUCCESS = """
		{
		  "transactionRef": "%s",
		  "transactionType": "CLAIM_PAYOUT",
		  "businessReference": "claim-payout:100",
		  "sourceAccountRef": "%s",
		  "destinationAccountRef": "%s",
		  "amount": 28460,
		  "currency": "KRW",
		  "status": "SUCCEEDED",
		  "failureCode": null,
		  "requestedAt": "2026-12-06T12:00:00+09:00",
		  "completedAt": "%s"
		}
		""".formatted(TRANSACTION, INSURER, ACCOUNT, COMPLETED_AT);

	@Mock
	private WonbankHttpClient http;

	private WonbankClaimPayoutTransactionQueryClient client;

	@BeforeEach
	void setUp() {
		client = new WonbankClaimPayoutTransactionQueryClient(http, new ObjectMapper());
	}

	@Test
	@DisplayName("지급 ID로 성공 거래를 조회하고 지급 완료 결과로 변환한다")
	void findsSuccessfulTransaction() {
		stubResponse(200, SUCCESS);

		Optional<WonbankClaimPayoutTransactionResponse> found = client.find(request(), ACCOUNT);

		assertThat(found).isPresent();

		WonbankClaimPayoutTransactionResponse transaction = found.orElseThrow();

		assertThat(transaction.status()).isEqualTo(Status.SUCCEEDED);
		assertThat(transaction.businessReference()).isEqualTo("claim-payout:100");

		WonbankClaimPayoutResponse payment = transaction.toPaymentResponse(PAYOUT_ID);

		assertThat(payment.payoutId()).isEqualTo(PAYOUT_ID);
		assertThat(payment.transactionRef()).isEqualTo(TRANSACTION);
		assertThat(payment.insurerAccountRef()).isEqualTo(INSURER);
		assertThat(payment.destinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(payment.amount()).isEqualTo(AMOUNT);
		assertThat(payment.currency()).isEqualTo("KRW");
		assertThat(payment.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED_AT));

		verify(http).get(PATH);
	}

	@Test
	@DisplayName("명확한 거래 미발견 응답만 빈 결과로 반환한다")
	void returnsEmptyForTransactionNotFound() {
		stubResponse(404, """
			{"code":"TRANSACTION_NOT_FOUND"}
			""");

		assertThat(client.find(request(), ACCOUNT)).isEmpty();
	}

	@Test
	@DisplayName("다른 종류의 404 응답을 거래 미발견으로 처리하지 않는다")
	void rejectsUnknownNotFoundResponse() {
		stubResponse(404, """
			{"code":"UNKNOWN_RESOURCE"}
			""");

		assertReason(Reason.UNAVAILABLE);
	}

	@ParameterizedTest
	@ValueSource(strings = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("성공하지 않은 거래도 조회하되 지급 완료로 변환하지 않는다")
	void doesNotCompleteUnsuccessfulTransaction(String status) {
		String payload = SUCCESS.replace("\"SUCCEEDED\"", "\"" + status + "\"")
			.replace("\"" + COMPLETED_AT + "\"", "null");

		stubResponse(200, payload);

		WonbankClaimPayoutTransactionResponse transaction = client.find(request(), ACCOUNT).orElseThrow();

		assertThat(transaction.status()).isEqualTo(Status.valueOf(status));

		assertThatThrownBy(() -> transaction.toPaymentResponse(PAYOUT_ID)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("성공 거래를 다른 지급 ID의 완료 결과로 변환할 수 없다")
	void rejectsConversionForDifferentPayout() {
		stubResponse(200, SUCCESS);

		WonbankClaimPayoutTransactionResponse transaction = client.find(request(), ACCOUNT).orElseThrow();

		assertThatThrownBy(() -> transaction.toPaymentResponse(PAYOUT_ID + 1L)).isInstanceOf(
			IllegalStateException.class);
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("업무 참조값·금액·수령 계좌·거래 유형이 다르면 거절한다")
	void rejectsMismatchedTransaction(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<String> mismatchedResponses() {
		return Stream.of(SUCCESS.replace("claim-payout:100", "claim-payout:101"),
			SUCCESS.replace("\"amount\": 28460", "\"amount\": 28461"), SUCCESS.replace(ACCOUNT, OTHER_ACCOUNT),
			SUCCESS.replace("\"CLAIM_PAYOUT\"", "\"PREMIUM\""));
	}

	@ParameterizedTest
	@MethodSource("invalidResponses")
	@DisplayName("잘못된 JSON과 불완전하거나 모순된 거래 결과를 거절한다")
	void rejectsInvalidTransaction(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse();
	}

	static Stream<String> invalidResponses() {
		return Stream.of("{}", "[]", "null", "invalid-json",

			SUCCESS + "{}",

			SUCCESS.replace("\"amount\": 28460", "\"amount\": 28460, \"amount\": 28460"),

			SUCCESS.replace("\"amount\": 28460", "\"amount\": \"28460\""),

			SUCCESS.replace("\"amount\": 28460", "\"amount\": 28460.0"),

			SUCCESS.replace("\"amount\": 28460", "\"amount\": 9223372036854775808"),

			SUCCESS.replace("\"amount\": 28460", "\"amount\": 0"),

			SUCCESS.replace("\"failureCode\": null,", ""),

			SUCCESS.replace("\"failureCode\": null", "\"failureCode\": \"BANK_ERROR\""),

			SUCCESS.replace("\"completedAt\": \"" + COMPLETED_AT + "\"", "\"completedAt\": null"),

			SUCCESS.replace("\"completedAt\": \"" + COMPLETED_AT + "\"", "\"otherField\": null"),

			// 처리 중 거래에 완료 시각이 있으면 모순된 응답이다.
			SUCCESS.replace("\"SUCCEEDED\"", "\"PROCESSING\""),

			SUCCESS.replace("\"SUCCEEDED\"", "\"UNKNOWN_STATUS\""),

			SUCCESS.replace(TRANSACTION, "invalid-uuid"), SUCCESS.replace("\"KRW\"", "\"USD\""),

			SUCCESS.replace(COMPLETED_AT, "2026-12-06T12:00:01.123456789+09:00"),

			SUCCESS.replace(COMPLETED_AT, "9999-12-31T23:59:59-01:00"));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("조회 오류를 인증·요청·일시 장애로 구분한다")
	void mapsRejectedResponse(int status, String body, Reason expectedReason) {
		stubResponse(status, body);

		assertReason(expectedReason);
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(401, "", Reason.AUTHENTICATION_FAILED), Arguments.of(403, """
				{"code":"ACCESS_DENIED"}
				""", Reason.AUTHENTICATION_FAILED), Arguments.of(403, """
				{"code":"SERVICE_ACCESS_DENIED"}
				""", Reason.AUTHENTICATION_FAILED), Arguments.of(400, """
				{"code":"INVALID_REQUEST"}
				""", Reason.INVALID_REQUEST), Arguments.of(503, "", Reason.UNAVAILABLE),
			Arguments.of(500, "", Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("조회 시간 초과를 거래 미발견으로 바꾸지 않는다")
	void propagatesTimeout() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.get(PATH)).thenThrow(timeout);

		assertThatThrownBy(() -> client.find(request(), ACCOUNT)).isSameAs(timeout);
	}

	@Test
	@DisplayName("예상 수령 계좌가 잘못되면 HTTP 요청을 보내지 않는다")
	void rejectsInvalidAccountBeforeSending() {
		assertThatThrownBy(() -> client.find(request(), "invalid-account")).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	private WonbankClaimPayoutRequest request() {
		return new WonbankClaimPayoutRequest(PAYOUT_ID, "42", GRANT, AMOUNT);
	}

	private void stubResponse(int status, String body) {
		when(http.get(PATH)).thenReturn(new WonbankHttpResponse(status, body));
	}

	private void assertInvalidResponse() {
		assertThatThrownBy(() -> client.find(request(), ACCOUNT)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	private void assertReason(Reason expectedReason) {
		assertThatThrownBy(() -> client.find(request(), ACCOUNT)).isInstanceOfSatisfying(
			WonbankClaimPayoutException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(expectedReason));
	}
}