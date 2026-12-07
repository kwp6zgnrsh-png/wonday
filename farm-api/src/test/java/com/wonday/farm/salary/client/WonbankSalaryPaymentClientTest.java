package com.wonday.farm.banking.salary.client;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 급여 지급·조회 클라이언트 단위 테스트")
class WonbankSalaryPaymentClientTest {

	private static final long ASSIGNMENT_ID = 31L;
	private static final long AMOUNT = 120_000L;

	private static final String PAYMENT_PATH = "/api/internal/salary-payments";

	private static final String QUERY_PATH = "/api/internal/transactions/salary-payments/31";

	private static final String TRANSACTION_REF = "11111111-1111-4111-8111-111111111111";

	private static final String EMPLOYER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String WORKER_ACCOUNT = "33333333-3333-4333-8333-333333333333";

	private static final String EMPLOYER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String WORKER_GRANT = "55555555-5555-4555-8555-555555555555";

	private static final String OTHER_ACCOUNT = "66666666-6666-4666-8666-666666666666";

	private static final String COMPLETED_AT = "2026-12-07T12:00:00.123456+09:00";

	private static final String SUCCESS = """
		{
		  "workAssignmentId": 31,
		  "transactionRef": "%s",
		  "employerAccountRef": "%s",
		  "workerAccountRef": "%s",
		  "amount": 120000,
		  "currency": "KRW",
		  "completedAt": "%s"
		}
		""".formatted(TRANSACTION_REF, EMPLOYER_ACCOUNT, WORKER_ACCOUNT, COMPLETED_AT);

	private static final String QUERY_SUCCESS = """
		{
		  "transactionRef": "%s",
		  "transactionType": "SALARY",
		  "businessReference": "salary:31",
		  "sourceAccountRef": "%s",
		  "destinationAccountRef": "%s",
		  "amount": 120000,
		  "currency": "KRW",
		  "status": "SUCCEEDED",
		  "failureCode": null,
		  "requestedAt": "2026-12-07T11:59:59+09:00",
		  "completedAt": "%s"
		}
		""".formatted(TRANSACTION_REF, EMPLOYER_ACCOUNT, WORKER_ACCOUNT, COMPLETED_AT);

	private static final String RESOLUTION_PATH =
		"/api/internal/salary-payments/resolve";

	private static final String RETRY_ALLOWED = """
		{
		  "workAssignmentId": 31,
		  "attemptNumber": 1,
		  "status": "RETRY_ALLOWED",
		  "nextAttemptNumber": 2,
		  "payment": null
		}
		""";

	private static final String RESOLVED_PAID = """
		{
		  "workAssignmentId": 31,
		  "attemptNumber": 1,
		  "status": "PAID",
		  "nextAttemptNumber": null,
		  "payment": %s
		}
		""".formatted(SUCCESS);

	private WonbankHttpClient http;
	private ObjectMapper objectMapper;
	private com.wonday.farm.banking.salary.client.WonbankSalaryPaymentClient client;

	@BeforeEach
	void setUp() {
		http = mock(WonbankHttpClient.class);
		objectMapper = new ObjectMapper();
		client = new com.wonday.farm.banking.salary.client.WonbankSalaryPaymentClient(http, objectMapper);
	}

	@Test
	@DisplayName("농업 회원 ID와 동의 및 금액을 전송하고 지급 완료 결과를 반환한다")
	void paysSalary() {
		stubPayment(200, SUCCESS);

		WonbankSalaryPaymentResult result = pay();

		assertResult(result);

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PAYMENT_PATH), bodyCaptor.capture());

		JsonNode body = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(body.get("workAssignmentId").longValue()).isEqualTo(ASSIGNMENT_ID);
		assertThat(body.get("employerExternalMemberId").asString()).isEqualTo("10");
		assertThat(body.get("workerExternalMemberId").asString()).isEqualTo("5");
		assertThat(body.get("employerGrantRef").asString()).isEqualTo(EMPLOYER_GRANT);
		assertThat(body.get("workerGrantRef").asString()).isEqualTo(WORKER_GRANT);
		assertThat(body.get("amount").longValue()).isEqualTo(AMOUNT);
	}

	@Test
	@DisplayName("근로배정 ID로 완료 거래를 조회하고 지급 결과로 변환한다")
	void findsCompletedPayment() {
		stubQuery(200, QUERY_SUCCESS);

		Optional<WonbankSalaryPaymentResult> result = find();

		assertThat(result).isPresent();
		assertResult(result.orElseThrow());
		verify(http).get(QUERY_PATH);
	}

	@Test
	@DisplayName("거래 미발견 코드가 있는 404만 빈 조회 결과로 반환한다")
	void returnsEmptyForTransactionNotFound() {
		stubQuery(404, """
			{"code":"TRANSACTION_NOT_FOUND","message":"조회 가능한 거래가 없습니다."}
			""");

		assertThat(find()).isEmpty();
	}

	@Test
	@DisplayName("다른 오류 코드의 404는 거래 미발견으로 처리하지 않는다")
	void rejectsUnexpectedNotFound() {
		stubQuery(404, """
			{"code":"ENDPOINT_NOT_FOUND","message":"없는 경로"}
			""");

		assertInvalidResponse(this::find);
	}

	@ParameterizedTest
	@ValueSource(strings = {"120001", "120000.75", "\"120000\"", "null", "true", "9223372036854775808"})
	@DisplayName("요청 금액과 다르거나 정수 long 형식이 아닌 지급 응답을 거절한다")
	void rejectsInvalidAmount(String amountToken) {
		stubPayment(200, SUCCESS.replace("\"amount\": 120000", "\"amount\": " + amountToken));

		assertInvalidResponse(this::pay);
	}

	@ParameterizedTest
	@ValueSource(strings = {"employer", "worker"})
	@DisplayName("지급 응답의 출금 또는 수령 계좌가 저장된 요청과 다르면 거절한다")
	void rejectsDifferentAccount(String party) {
		String original = "employer".equals(party) ? EMPLOYER_ACCOUNT : WORKER_ACCOUNT;

		stubPayment(200, SUCCESS.replace(original, OTHER_ACCOUNT));

		assertInvalidResponse(this::pay);
	}

	@Test
	@DisplayName("다른 근로배정에 대한 지급 응답을 거절한다")
	void rejectsDifferentAssignment() {
		stubPayment(200, SUCCESS.replace("\"workAssignmentId\": 31", "\"workAssignmentId\": 32"));

		assertInvalidResponse(this::pay);
	}

	@ParameterizedTest
	@MethodSource("invalidSuccessPayloads")
	@DisplayName("필수 값 오류·중복 필드·후행 JSON이 있는 성공 응답을 거절한다")
	void rejectsMalformedSuccess(String payload) {
		stubPayment(200, payload);

		assertInvalidResponse(this::pay);
	}

	private static Stream<String> invalidSuccessPayloads() {
		return Stream.of("{}", "[]", "null", "{", SUCCESS + "{}",
			SUCCESS.replace("\"amount\": 120000", "\"amount\": 120000, \"amount\": 120000"),
			SUCCESS.replace(TRANSACTION_REF, "invalid-uuid"),
			SUCCESS.replace("\"currency\": \"KRW\"", "\"currency\": \"USD\""),
			SUCCESS.replace(COMPLETED_AT, "invalid-time"),
			SUCCESS.replace(COMPLETED_AT, "2026-12-07T12:00:00.123456789+09:00"));
	}

	@ParameterizedTest
	@CsvSource({"400, INVALID_REQUEST, INVALID_REQUEST", "403, SALARY_PAYMENT_NOT_AUTHORIZED, NOT_AUTHORIZED",
		"403, SERVICE_ACCESS_DENIED, AUTHENTICATION_FAILED", "409, SALARY_PAYMENT_CONFLICT, CONFLICT",
		"409, SALARY_PAYMENT_ATTEMPT_BLOCKED, ATTEMPT_BLOCKED",
		"503, SALARY_PAYMENT_UNAVAILABLE, UNAVAILABLE"})
	@DisplayName("원뱅킹 지급 거절을 정해진 업무 예외로 변환한다")
	void mapsPaymentRejection(int status, String code, Reason expected) {
		stubPayment(status, """
			{"code":"%s","message":"원격 서버 메시지"}
			""".formatted(code));

		assertThatThrownBy(this::pay).isInstanceOfSatisfying(WonbankSalaryPaymentException.class, exception -> {
			assertThat(exception.getReason()).isEqualTo(expected);
			assertThat(exception.getMessage()).doesNotContain("원격 서버 메시지");
		});
	}

	@Test
	@DisplayName("401 응답은 서버 인증 설정 오류로 처리한다")
	void mapsAuthenticationFailure() {
		stubPayment(401, "");

		assertThatThrownBy(this::pay).isInstanceOfSatisfying(WonbankSalaryPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.AUTHENTICATION_FAILED));
	}

	@Test
	@DisplayName("지급 통신 타임아웃을 그대로 전달하고 자체 재전송하지 않는다")
	void propagatesPaymentTimeoutWithoutRetry() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PAYMENT_PATH), anyString())).thenThrow(timeout);

		assertThatThrownBy(this::pay).isSameAs(timeout);

		verify(http).post(eq(PAYMENT_PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("조회 통신 실패를 거래 미발견으로 바꾸지 않는다")
	void propagatesQueryFailure() {
		WonbankCommunicationException failure = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TRANSPORT_ERROR);

		when(http.get(QUERY_PATH)).thenThrow(failure);

		assertThatThrownBy(this::find).isSameAs(failure);
	}

	@ParameterizedTest
	@ValueSource(strings = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("성공이 확인되지 않은 거래를 완료 결과나 미발견으로 바꾸지 않는다")
	void doesNotTreatUnconfirmedTransactionAsSuccess(String status) {
		stubQuery(200, QUERY_SUCCESS.replace("\"status\": \"SUCCEEDED\"", "\"status\": \"" + status + "\""));

		assertThatThrownBy(this::find).isInstanceOfSatisfying(WonbankSalaryPaymentException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.UNAVAILABLE));
	}

	@ParameterizedTest
	@MethodSource("mismatchedQueryPayloads")
	@DisplayName("거래 종류·업무 참조값·계좌·금액·완료 근거가 다른 조회 결과를 거절한다")
	void rejectsMismatchedQuery(String payload) {
		stubQuery(200, payload);

		assertInvalidResponse(this::find);
	}

	@Test
	@DisplayName("기존 지급 요청과 시도 번호를 보내고 다음 시도 허용 결과를 받는다")
	void resolvesBlockedAttempt() {
		when(http.post(eq(RESOLUTION_PATH), anyString()))
			.thenReturn(new WonbankHttpResponse(200, RETRY_ALLOWED));

		WonbankSalaryPaymentResolution result = resolve();

		assertThat(result.status())
			.isEqualTo(WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED);
		assertThat(result.attemptNumber()).isEqualTo(1L);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);
		assertThat(result.payment()).isNull();

		ArgumentCaptor<String> bodyCaptor =
			ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(RESOLUTION_PATH), bodyCaptor.capture());

		JsonNode body = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(body.get("workAssignmentId").longValue()).isEqualTo(31L);
		assertThat(body.get("attemptNumber").longValue()).isEqualTo(1L);
		assertThat(body.get("employerGrantRef").asString())
			.isEqualTo(EMPLOYER_GRANT);
		assertThat(body.get("workerGrantRef").asString())
			.isEqualTo(WORKER_GRANT);
	}

	@Test
	@DisplayName("정리 결과가 이미 지급 완료라면 기존 성공 결과를 반환한다")
	void resolvesExistingSuccess() {
		when(http.post(eq(RESOLUTION_PATH), anyString()))
			.thenReturn(new WonbankHttpResponse(200, RESOLVED_PAID));

		WonbankSalaryPaymentResolution result = resolve();

		assertThat(result.status())
			.isEqualTo(WonbankSalaryPaymentResolution.Status.PAID);
		assertThat(result.nextAttemptNumber()).isNull();
		assertThat(result.payment()).isNotNull();

		assertResult(java.util.Objects.requireNonNull(result.payment()));
	}

	@ParameterizedTest
	@MethodSource("invalidResolutionPayloads")
	@DisplayName("다른 근무·시도 또는 잘못된 정리 결과는 거절한다")
	void rejectsInvalidResolution(String payload) {
		when(http.post(eq(RESOLUTION_PATH), anyString()))
			.thenReturn(new WonbankHttpResponse(200, payload));

		assertInvalidResponse(this::resolve);
	}

	@Test
	@DisplayName("정리 요청 타임아웃은 시도 차단 성공으로 취급하지 않는다")
	void propagatesResolutionTimeout() {
		WonbankCommunicationException timeout =
			new WonbankCommunicationException(
				WonbankCommunicationException.Reason.TIMEOUT
			);

		when(http.post(eq(RESOLUTION_PATH), anyString()))
			.thenThrow(timeout);

		assertThatThrownBy(this::resolve).isSameAs(timeout);
	}

	private WonbankSalaryPaymentResolution resolve() {
		return client.resolve(
			request(),
			EMPLOYER_ACCOUNT,
			WORKER_ACCOUNT
		);
	}

	private static Stream<String> invalidResolutionPayloads() {
		return Stream.of(
			RETRY_ALLOWED.replace(
				"\"workAssignmentId\": 31",
				"\"workAssignmentId\": 32"
			),
			RETRY_ALLOWED.replace(
				"\"attemptNumber\": 1",
				"\"attemptNumber\": 2"
			),
			RETRY_ALLOWED.replace(
				"\"nextAttemptNumber\": 2",
				"\"nextAttemptNumber\": 3"
			),
			RETRY_ALLOWED.replace(
				"\"nextAttemptNumber\": 2",
				"\"nextAttemptNumber\": 2.0"
			),
			RETRY_ALLOWED.replace(
				"\"nextAttemptNumber\": 2",
				"\"nextAttemptNumber\": \"2\""
			),
			RETRY_ALLOWED.replace(
				"\"nextAttemptNumber\": 2",
				"\"nextAttemptNumber\": null"
			),
			RETRY_ALLOWED.replace(
				"\"payment\": null",
				"\"payment\": {}"
			),
			RETRY_ALLOWED.replace("\"RETRY_ALLOWED\"", "\"UNKNOWN\""),
			RESOLVED_PAID.replace(
				"\"nextAttemptNumber\": null",
				"\"nextAttemptNumber\": 2"
			),
			RESOLVED_PAID.replace(
				"\"amount\": 120000",
				"\"amount\": 120001"
			),
			RESOLVED_PAID.replace(EMPLOYER_ACCOUNT, OTHER_ACCOUNT),
			RESOLVED_PAID.replace(
				"\"workAssignmentId\": 31",
				"\"workAssignmentId\": 32"
			)
		);
	}

	private static Stream<String> mismatchedQueryPayloads() {
		return Stream.of(QUERY_SUCCESS.replace("\"SALARY\"", "\"PREMIUM\""),
			QUERY_SUCCESS.replace("\"salary:31\"", "\"salary:32\""),
			QUERY_SUCCESS.replace(EMPLOYER_ACCOUNT, OTHER_ACCOUNT),
			QUERY_SUCCESS.replace(WORKER_ACCOUNT, OTHER_ACCOUNT),
			QUERY_SUCCESS.replace("\"amount\": 120000", "\"amount\": 120001"),
			QUERY_SUCCESS.replace("\"failureCode\": null", "\"failureCode\": \"FAILED\""),
			QUERY_SUCCESS.replace(COMPLETED_AT, "2026-12-07T11:59:58+09:00"));
	}

	private WonbankSalaryPaymentResult pay() {
		return client.pay(request(), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
	}

	private Optional<WonbankSalaryPaymentResult> find() {
		return client.find(ASSIGNMENT_ID, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
	}

	private static WonbankSalaryPaymentRequest request() {
		return new WonbankSalaryPaymentRequest(ASSIGNMENT_ID, "10", "5", EMPLOYER_GRANT, WORKER_GRANT, AMOUNT);
	}

	private void stubPayment(int status, String body) {
		when(http.post(eq(PAYMENT_PATH), anyString())).thenReturn(new WonbankHttpResponse(status, body));
	}

	private void stubQuery(int status, String body) {
		when(http.get(QUERY_PATH)).thenReturn(new WonbankHttpResponse(status, body));
	}

	private static void assertResult(WonbankSalaryPaymentResult result) {
		assertThat(result.workAssignmentId()).isEqualTo(ASSIGNMENT_ID);
		assertThat(result.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(result.employerAccountRef()).isEqualTo(EMPLOYER_ACCOUNT);
		assertThat(result.workerAccountRef()).isEqualTo(WORKER_ACCOUNT);
		assertThat(result.amount()).isEqualTo(AMOUNT);
		assertThat(result.currency()).isEqualTo("KRW");
		assertThat(result.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED_AT));
	}

	private static void assertInvalidResponse(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}
}
