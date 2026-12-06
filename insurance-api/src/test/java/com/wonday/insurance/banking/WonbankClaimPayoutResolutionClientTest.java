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
import com.wonday.insurance.banking.WonbankClaimPayoutResolutionResponse.Status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 보험금 지급 시도 정리 클라이언트 단위 테스트")
class WonbankClaimPayoutResolutionClientTest {

	private static final String PATH = "/api/internal/claim-payouts/resolve";

	private static final String ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String GRANT = "22222222-2222-4222-8222-222222222222";

	private static final String TRANSACTION = "33333333-3333-4333-8333-333333333333";

	private static final String INSURER = "44444444-4444-4444-8444-444444444444";

	private static final String OTHER_ACCOUNT = "55555555-5555-4555-8555-555555555555";

	private static final String COMPLETED_AT = "2026-12-07T12:00:00.123456+09:00";

	private static final WonbankClaimPayoutRequest REQUEST = new WonbankClaimPayoutRequest(100L, "42", GRANT, 28_460L,
		1L);

	private static final String RETRY_ALLOWED = """
		{
		  "payoutId": 100,
		  "attemptNumber": 1,
		  "status": "RETRY_ALLOWED",
		  "nextAttemptNumber": 2,
		  "payment": null
		}
		""";

	private static final String PAID = """
		{
		  "payoutId": 100,
		  "attemptNumber": 1,
		  "status": "PAID",
		  "nextAttemptNumber": null,
		  "payment": {
		    "payoutId": 100,
		    "transactionRef": "%s",
		    "insurerAccountRef": "%s",
		    "destinationAccountRef": "%s",
		    "amount": 28460,
		    "currency": "KRW",
		    "completedAt": "%s"
		  }
		}
		""".formatted(TRANSACTION, INSURER, ACCOUNT, COMPLETED_AT);

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;

	private WonbankClaimPayoutResolutionClient client;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();
		client = new WonbankClaimPayoutResolutionClient(http, objectMapper);
	}

	@Test
	@DisplayName("기존 요청과 시도 번호를 보내고 다음 시도 허용 결과를 반환한다")
	void sendsOriginalRequestAndReturnsRetryPermission() {
		stubResponse(200, RETRY_ALLOWED);

		WonbankClaimPayoutResolutionResponse result = client.resolve(REQUEST, ACCOUNT);

		assertThat(result.payoutId()).isEqualTo(100L);
		assertThat(result.attemptNumber()).isEqualTo(1L);
		assertThat(result.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);
		assertThat(result.payment()).isNull();

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), bodyCaptor.capture());

		JsonNode sent = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(sent.isObject()).isTrue();
		assertThat(sent.size()).isEqualTo(5);

		assertThat(sent.get("payoutId").isIntegralNumber()).isTrue();
		assertThat(sent.get("payoutId").longValue()).isEqualTo(100L);

		assertThat(sent.get("externalMemberId").asString()).isEqualTo("42");
		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT);

		assertThat(sent.get("amount").isIntegralNumber()).isTrue();
		assertThat(sent.get("amount").longValue()).isEqualTo(28_460L);

		assertThat(sent.get("attemptNumber").isIntegralNumber()).isTrue();
		assertThat(sent.get("attemptNumber").longValue()).isEqualTo(1L);
	}

	@Test
	@DisplayName("이전 지급이 성공했다면 기존 거래 정보를 반환한다")
	void returnsExistingSuccessfulPayment() {
		stubResponse(200, PAID);

		WonbankClaimPayoutResolutionResponse result = client.resolve(REQUEST, ACCOUNT);

		assertThat(result.status()).isEqualTo(Status.PAID);
		assertThat(result.nextAttemptNumber()).isNull();

		WonbankClaimPayoutResponse payment = result.payment();

		assertThat(payment).isNotNull();
		assertThat(payment.payoutId()).isEqualTo(100L);
		assertThat(payment.transactionRef()).isEqualTo(TRANSACTION);
		assertThat(payment.insurerAccountRef()).isEqualTo(INSURER);
		assertThat(payment.destinationAccountRef()).isEqualTo(ACCOUNT);
		assertThat(payment.amount()).isEqualTo(28_460L);
		assertThat(payment.currency()).isEqualTo("KRW");
		assertThat(payment.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED_AT));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidResponses")
	@DisplayName("요청과 다르거나 형식이 잘못된 정리 결과는 거절한다")
	void rejectsInvalidResponse(String description, String payload) {
		stubResponse(200, payload);

		assertThatThrownBy(() -> client.resolve(REQUEST, ACCOUNT)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of("다른 지급 ID", RETRY_ALLOWED.replace("\"payoutId\": 100", "\"payoutId\": 101")),
			Arguments.of("다른 시도 번호", RETRY_ALLOWED.replace("\"attemptNumber\": 1", "\"attemptNumber\": 2")
				.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": 3")), Arguments.of("다음 시도 번호가 두 단계 증가",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": 3")),
			Arguments.of("다음 시도 번호가 소수",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": 2.0")),
			Arguments.of("다음 시도 번호가 문자열",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": \"2\"")),
			Arguments.of("다음 시도 번호가 long 범위 초과",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": 9223372036854775808")),
			Arguments.of("재시도 허용인데 다음 번호 없음",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": null")),
			Arguments.of("재시도 허용인데 payment 필드 누락",
				RETRY_ALLOWED.replace("\"nextAttemptNumber\": 2,\n  \"payment\": null", "\"nextAttemptNumber\": 2")),
			Arguments.of("완료인데 성공 거래 없음", RETRY_ALLOWED.replace("\"RETRY_ALLOWED\"", "\"PAID\"")
				.replace("\"nextAttemptNumber\": 2", "\"nextAttemptNumber\": null")),
			Arguments.of("완료인데 다음 시도 번호 포함", PAID.replace("\"nextAttemptNumber\": null", "\"nextAttemptNumber\": 2")),
			Arguments.of("성공 거래의 지급 ID 불일치",
				PAID.replace("\"payment\": {\n    \"payoutId\": 100", "\"payment\": {\n    \"payoutId\": 101")),
			Arguments.of("성공 거래의 금액 불일치", PAID.replace("\"amount\": 28460", "\"amount\": 28461")),
			Arguments.of("성공 거래의 수령 계좌 불일치", PAID.replace(ACCOUNT, OTHER_ACCOUNT)),
			Arguments.of("성공 거래의 금액이 소수", PAID.replace("\"amount\": 28460", "\"amount\": 28460.0")),
			Arguments.of("지원하지 않는 상태", RETRY_ALLOWED.replace("\"RETRY_ALLOWED\"", "\"UNKNOWN\"")),
			Arguments.of("중복 JSON 필드",
				RETRY_ALLOWED.replace("\"payoutId\": 100", "\"payoutId\": 100, \"payoutId\": 100")),
			Arguments.of("JSON 뒤에 추가 문서", RETRY_ALLOWED + "{}"), Arguments.of("배열 응답", "[]"),
			Arguments.of("잘못된 JSON", "{"));
	}

	@ParameterizedTest(name = "상태={0}, 코드={1}")
	@MethodSource("rejectedResponses")
	@DisplayName("원뱅킹 거절 응답을 해당 오류 사유로 변환한다")
	void mapsRejectedResponse(int status, String code, Reason expected) {
		stubResponse(status, """
			{"code":"%s","message":"테스트용 거절"}
			""".formatted(code));

		assertThatThrownBy(() -> client.resolve(REQUEST, ACCOUNT)).isInstanceOfSatisfying(
			WonbankClaimPayoutException.class, exception -> assertThat(exception.getReason()).isEqualTo(expected));
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(401, "UNAUTHORIZED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "CLAIM_PAYOUT_NOT_AUTHORIZED", Reason.NOT_AUTHORIZED),
			Arguments.of(400, "INVALID_REQUEST", Reason.INVALID_REQUEST),
			Arguments.of(409, "CLAIM_PAYOUT_CONFLICT", Reason.CONFLICT),
			Arguments.of(503, "SERVICE_UNAVAILABLE", Reason.UNAVAILABLE),
			Arguments.of(404, "NOT_FOUND", Reason.UNAVAILABLE), Arguments.of(403, "UNKNOWN_CODE", Reason.UNAVAILABLE));
	}

	@Test
	@DisplayName("통신 시간 초과를 재시도 허용으로 바꾸지 않고 그대로 전달한다")
	void propagatesTimeout() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(timeout);

		assertThatThrownBy(() -> client.resolve(REQUEST, ACCOUNT)).isSameAs(timeout);

		verify(http, times(1)).post(eq(PATH), anyString());
	}

	private void stubResponse(int status, String payload) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, payload));
	}
}