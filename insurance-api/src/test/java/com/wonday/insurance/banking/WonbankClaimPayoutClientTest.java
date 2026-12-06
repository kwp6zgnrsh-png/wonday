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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankClaimPayoutException.Reason;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험금 지급 클라이언트 단위 테스트")
class WonbankClaimPayoutClientTest {

	private static final String PATH = "/api/internal/claim-payouts";

	private static final long PAYOUT_ID = 100L;

	private static final long AMOUNT = 28_460L;

	private static final String MEMBER_ID = "42";

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String TRANSACTION = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER = "44444444-4444-4444-8444-444444444444";

	private static final String OTHER_ACCOUNT = "55555555-5555-4555-8555-555555555555";

	private static final String COMPLETED_AT = "2026-12-06T12:00:00.123456+09:00";

	private static final String SUCCESS = """
		{
		  "payoutId": 100,
		  "transactionRef": "%s",
		  "insurerAccountRef": "%s",
		  "destinationAccountRef": "%s",
		  "amount": 28460,
		  "currency": "KRW",
		  "completedAt": "%s"
		}
		""".formatted(TRANSACTION, INSURER, ACCOUNT, COMPLETED_AT);

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;

	private WonbankClaimPayoutClient client;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();

		client = new WonbankClaimPayoutClient(http, objectMapper);
	}

	@Test
	@DisplayName("지급 요청을 전송하고 요청과 일치하는 성공 결과를 반환한다")
	void sendsRequestAndReturnsSuccess() {
		stubResponse(200, SUCCESS);

		WonbankClaimPayoutResponse result = client.pay(request(), ACCOUNT);

		assertThat(result.payoutId()).isEqualTo(PAYOUT_ID);
		assertThat(result.transactionRef()).isEqualTo(TRANSACTION);
		assertThat(result.insurerAccountRef()).isEqualTo(INSURER);
		assertThat(result.destinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(result.amount()).isEqualTo(AMOUNT);
		assertThat(result.currency()).isEqualTo("KRW");
		assertThat(result.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED_AT));

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), bodyCaptor.capture());

		JsonNode sent = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(sent.isObject()).isTrue();
		assertThat(sent.size()).isEqualTo(5);

		assertThat(sent.get("attemptNumber")).isNotNull();
		assertThat(sent.get("attemptNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("attemptNumber").longValue()).isEqualTo(1L);
		assertThat(sent.get("payoutId").isIntegralNumber()).isTrue();
		assertThat(sent.get("payoutId").longValue()).isEqualTo(PAYOUT_ID);

		assertThat(sent.get("externalMemberId").asString()).isEqualTo(MEMBER_ID);

		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT);

		assertThat(sent.get("amount").isIntegralNumber()).isTrue();
		assertThat(sent.get("amount").longValue()).isEqualTo(AMOUNT);

		// 계좌번호와 서버 토큰은 지급 요청 DTO에 포함하지 않는다.
		assertThat(sent.has("accountNumber")).isFalse();
		assertThat(sent.has("serviceToken")).isFalse();
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("지급 ID·금액·수령 계좌가 다르면 성공 응답도 거절한다")
	void rejectsMismatchedSuccess(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse(() -> client.pay(request(), ACCOUNT));
	}

	static Stream<String> mismatchedResponses() {
		return Stream.of(SUCCESS.replace("\"payoutId\": 100", "\"payoutId\": 101"),
			SUCCESS.replace("\"amount\": 28460", "\"amount\": 28461"), SUCCESS.replace(ACCOUNT, OTHER_ACCOUNT));
	}

	@ParameterizedTest
	@MethodSource("invalidSuccessResponses")
	@DisplayName("성공 응답의 형식이나 필수 값이 잘못되면 거절한다")
	void rejectsInvalidSuccess(String payload) {
		stubResponse(200, payload);

		assertInvalidResponse(() -> client.pay(request(), ACCOUNT));
	}

	static Stream<String> invalidSuccessResponses() {
		return Stream.of("{}", "[]", "null", "invalid-json",

			// 중복 필드와 추가 JSON은 허용하지 않는다.
			SUCCESS.replace("\"payoutId\": 100", "\"payoutId\": 100, \"payoutId\": 100"), SUCCESS + "{}",

			// 정수 필드는 문자열·소수·범위 초과를 허용하지 않는다.
			SUCCESS.replace("\"payoutId\": 100", "\"payoutId\": \"100\""),
			SUCCESS.replace("\"amount\": 28460", "\"amount\": 28460.0"),
			SUCCESS.replace("\"amount\": 28460", "\"amount\": 9223372036854775808"),
			SUCCESS.replace("\"amount\": 28460", "\"amount\": 0"),

			// 참조값·통화·완료 시각도 검사한다.
			SUCCESS.replace(TRANSACTION, "invalid-uuid"), SUCCESS.replace(INSURER, ""),
			SUCCESS.replace("\"KRW\"", "\"USD\""), SUCCESS.replace(COMPLETED_AT, "invalid-time"),
			SUCCESS.replace(COMPLETED_AT, "2026-12-06T12:00:00.123456789+09:00"),
			SUCCESS.replace(COMPLETED_AT, "9999-12-31T23:59:59-01:00"));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("원뱅킹 오류 응답을 지급 오류 사유로 구분한다")
	void mapsRejectedResponse(int status, String payload, Reason expectedReason) {
		stubResponse(status, payload);

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT)).isInstanceOfSatisfying(
			WonbankClaimPayoutException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(expectedReason));
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(401, "", Reason.AUTHENTICATION_FAILED), Arguments.of(403, """
			{"code":"SERVICE_ACCESS_DENIED"}
			""", Reason.AUTHENTICATION_FAILED), Arguments.of(403, """
			{"code":"CLAIM_PAYOUT_NOT_AUTHORIZED"}
			""", Reason.NOT_AUTHORIZED), Arguments.of(400, """
			{"code":"INVALID_REQUEST"}
			""", Reason.INVALID_REQUEST), Arguments.of(409, """
			{"code":"CLAIM_PAYOUT_CONFLICT"}
			""", Reason.CONFLICT), Arguments.of(503, """
			{"code":"CLAIM_PAYOUT_UNAVAILABLE"}
			""", Reason.UNAVAILABLE), Arguments.of(500, "", Reason.UNAVAILABLE), Arguments.of(403, """
			{"code":"UNKNOWN_ERROR"}
			""", Reason.UNAVAILABLE), Arguments.of(201, SUCCESS, Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("거절 응답의 JSON이 잘못되면 잘못된 응답으로 처리한다")
	void rejectsMalformedErrorResponse() {
		stubResponse(403, "invalid-json");

		assertInvalidResponse(() -> client.pay(request(), ACCOUNT));
	}

	@Test
	@DisplayName("통신 시간 초과를 성공이나 확정 실패로 바꾸지 않는다")
	void propagatesTimeout() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(timeout);

		assertThatThrownBy(() -> client.pay(request(), ACCOUNT)).isSameAs(timeout);
	}

	@Test
	@DisplayName("예상 수령 계좌 참조값이 잘못되면 HTTP 요청을 보내지 않는다")
	void rejectsInvalidExpectedAccountBeforeSending() {
		assertThatThrownBy(() -> client.pay(request(), "invalid-account")).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("요청이 없으면 HTTP 요청을 보내지 않는다")
	void rejectsMissingRequestBeforeSending() {
		assertThatThrownBy(() -> client.pay(null, ACCOUNT)).isInstanceOf(NullPointerException.class);

		verifyNoInteractions(http);
	}

	private WonbankClaimPayoutRequest request() {
		return new WonbankClaimPayoutRequest(PAYOUT_ID, MEMBER_ID, GRANT, AMOUNT);
	}

	private void stubResponse(int status, String body) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, body));
	}

	private void assertInvalidResponse(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}
}