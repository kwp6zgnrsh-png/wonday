package com.wonday.farm.banking.salary.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;
import com.wonday.farm.banking.testsupport.WonbankHttpFixture;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@DisplayName("농업 급여 클라이언트 실제 HTTP 계약 통합 테스트")
class WonbankSalaryPaymentHttpIntegrationTest {

	private static final String SOURCE = "aaaaaaaa-1111-4111-8111-111111111111";
	private static final String DESTINATION = "bbbbbbbb-2222-4222-8222-222222222222";
	private static final String TRANSACTION = "cccccccc-3333-4333-8333-333333333333";
	private static final String EMPLOYER_GRANT = "dddddddd-4444-4444-8444-444444444444";
	private static final String WORKER_GRANT = "eeeeeeee-5555-4555-8555-555555555555";
	private static final String COMPLETED = "2026-12-07T12:00:01.123456+09:00";
	private static final String PAYMENT = """
		{"workAssignmentId":31,"transactionRef":"%s","employerAccountRef":"%s",
		 "workerAccountRef":"%s","amount":120000,"currency":"KRW","completedAt":"%s"}
		""".formatted(TRANSACTION, SOURCE, DESTINATION, COMPLETED);
	private static final String QUERY = """
		{"transactionRef":"%s","transactionType":"SALARY","businessReference":"salary:31",
		 "sourceAccountRef":"%s","destinationAccountRef":"%s","amount":120000,"currency":"KRW",
		 "status":"SUCCEEDED","failureCode":null,"requestedAt":"2026-12-07T12:00:00+09:00",
		 "completedAt":"%s"}
		""".formatted(TRANSACTION, SOURCE, DESTINATION, COMPLETED);
	private static final String RETRY = """
		{"workAssignmentId":31,"attemptNumber":1,"status":"RETRY_ALLOWED","nextAttemptNumber":2,"payment":null}
		""";

	private final ObjectMapper mapper = new ObjectMapper();
	private WonbankHttpFixture server;
	private WonbankSalaryPaymentClient client;

	@BeforeEach
	void setUp() throws Exception {
		server = new WonbankHttpFixture();
		client = new WonbankSalaryPaymentClient(server.client(), mapper);
	}

	@AfterEach
	void closeServer() throws Exception {
		server.close();
	}

	@Test
	@DisplayName("실제 POST에 서버 인증과 급여 스냅샷을 전송하고 일치하는 거래를 반환한다")
	void paysOverHttp() throws Exception {
		server.reply(200, PAYMENT);
		WonbankSalaryPaymentResult result = client.pay(request(), SOURCE.toUpperCase(), DESTINATION.toUpperCase());

		assertPayment(result);
		WonbankHttpFixture.Request sent = server.takeRequest();
		assertHeaders(sent, "POST", "/api/internal/salary-payments");
		JsonNode body = mapper.readTree(sent.body());
		assertThat(body.get("workAssignmentId").longValue()).isEqualTo(31L);
		assertThat(body.get("employerExternalMemberId").asString()).isEqualTo("10");
		assertThat(body.get("workerExternalMemberId").asString()).isEqualTo("5");
		assertThat(body.get("employerGrantRef").asString()).isEqualTo(EMPLOYER_GRANT);
		assertThat(body.get("workerGrantRef").asString()).isEqualTo(WORKER_GRANT);
		assertThat(body.get("attemptNumber").longValue()).isEqualTo(1L);
		assertThat(body.get("amount").longValue()).isEqualTo(120000L);
	}

	@Test
	@DisplayName("실제 GET으로 업무 키의 성공 거래를 확인하고 계좌와 시각을 보존한다")
	void queriesOverHttp() throws Exception {
		server.reply(200, QUERY);
		Optional<WonbankSalaryPaymentResult> result = client.find(31L, 120000L, SOURCE, DESTINATION);
		assertPayment(result.orElseThrow());
		assertHeaders(server.takeRequest(), "GET", "/api/internal/transactions/salary-payments/31");
	}

	@Test
	@DisplayName("정리 요청은 기존 동의와 시도 번호를 보내고 다음 번호만 허용한다")
	void resolvesRetryOverHttp() throws Exception {
		server.reply(200, RETRY);
		WonbankSalaryPaymentResolution result = client.resolve(request(), SOURCE, DESTINATION);
		assertThat(result.status()).isEqualTo(WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);
		assertThat(result.payment()).isNull();
		WonbankHttpFixture.Request sent = server.takeRequest();
		assertHeaders(sent, "POST", "/api/internal/salary-payments/resolve");
		JsonNode body = mapper.readTree(sent.body());
		assertThat(body.get("workAssignmentId").longValue()).isEqualTo(31L);
		assertThat(body.get("attemptNumber").longValue()).isEqualTo(1L);
		assertThat(body.get("employerGrantRef").asString()).isEqualTo(EMPLOYER_GRANT);
		assertThat(body.get("workerGrantRef").asString()).isEqualTo(WORKER_GRANT);
		assertThat(body.get("amount").longValue()).isEqualTo(120000L);
	}

	@Test
	@DisplayName("정리 응답이 PAID이면 새 지급 없이 원래 거래를 회수한다")
	void resolvesExistingPayment() {
		server.reply(200, """
			{"workAssignmentId":31,"attemptNumber":1,"status":"PAID","nextAttemptNumber":null,"payment":%s}
			""".formatted(PAYMENT));
		WonbankSalaryPaymentResolution result = client.resolve(request(), SOURCE, DESTINATION);
		assertThat(result.status()).isEqualTo(WonbankSalaryPaymentResolution.Status.PAID);
		assertThat(result.nextAttemptNumber()).isNull();
		assertPayment(java.util.Objects.requireNonNull(result.payment()));
		assertThat(server.calls()).isEqualTo(1);
	}

	@Test
	@DisplayName("정확한 미발견 오류의 404만 거래 없음으로 반환한다")
	void findsNoTransaction() {
		server.reply(404, "{\"code\":\"TRANSACTION_NOT_FOUND\"}");
		assertThat(client.find(31L, 120000L, SOURCE, DESTINATION)).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({"PAY,400,INVALID_REQUEST,INVALID_REQUEST", "PAY,403,SALARY_PAYMENT_NOT_AUTHORIZED,NOT_AUTHORIZED",
		"PAY,403,SERVICE_ACCESS_DENIED,AUTHENTICATION_FAILED", "PAY,409,SALARY_PAYMENT_CONFLICT,CONFLICT",
		"PAY,409,SALARY_PAYMENT_ATTEMPT_BLOCKED,ATTEMPT_BLOCKED", "PAY,503,UNKNOWN,UNAVAILABLE",
		"FIND,401,UNKNOWN,AUTHENTICATION_FAILED", "FIND,400,INVALID_REQUEST,INVALID_REQUEST",
		"FIND,403,SALARY_PAYMENT_NOT_AUTHORIZED,AUTHENTICATION_FAILED", "FIND,409,SALARY_PAYMENT_CONFLICT,UNAVAILABLE",
		"FIND,500,UNKNOWN,UNAVAILABLE", "RESOLVE,401,UNKNOWN,AUTHENTICATION_FAILED",
		"RESOLVE,403,SALARY_PAYMENT_NOT_AUTHORIZED,NOT_AUTHORIZED", "RESOLVE,409,SALARY_PAYMENT_ATTEMPT_BLOCKED,ATTEMPT_BLOCKED"})
	@DisplayName("은행의 HTTP 거절을 업무별 사유로 구분하고 임의 재전송하지 않는다")
	void mapsRejections(Operation operation, int status, String code, Reason reason) {
		server.reply(status, "{\"code\":\"" + code + "\",\"message\":\"원격 민감 오류\"}");
		assertThatThrownBy(() -> call(operation)).isInstanceOfSatisfying(WonbankSalaryPaymentException.class, error -> {
			assertThat(error.getReason()).isEqualTo(reason);
			assertThat(error.getMessage()).doesNotContain("원격 민감 오류");
		});
		assertThat(server.calls()).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("invalidPayloads")
	@DisplayName("HTTP 200이어도 업무·계좌·금액·정리 근거가 다르면 성공으로 반영하지 않는다")
	void rejectsInvalidPayload(Operation operation, String body) {
		server.reply(200, body);
		assertThatThrownBy(() -> call(operation)).isInstanceOfSatisfying(WonbankCommunicationException.class,
			error -> assertThat(error.getReason()).isEqualTo(WonbankCommunicationException.Reason.INVALID_RESPONSE));
		assertThat(server.calls()).isEqualTo(1);
	}

	static Stream<Arguments> invalidPayloads() {
		Stream<Arguments> common = Stream.of(Operation.values()).flatMap(operation ->
			Stream.of("{}", "[]", "null", "{", "{}{}").map(body -> Arguments.of(operation, body)));
		Stream<Arguments> payment = Stream.of(
			PAYMENT.replace("\"workAssignmentId\":31", "\"workAssignmentId\":32"),
			PAYMENT.replace(SOURCE, DESTINATION), PAYMENT.replace(DESTINATION, SOURCE),
			PAYMENT.replace(TRANSACTION, "1-1-1-1-1"), PAYMENT.replace("KRW", "USD"),
			PAYMENT.replace("120000", "120000.75"), PAYMENT.replace("120000", "\"120000\""),
			PAYMENT.replace("120000", "9223372036854775808"), PAYMENT.replace("120000", "0"),
			PAYMENT.replace("120000", "null"), PAYMENT.replace("120000", "120000,\"amount\":120000"),
			PAYMENT.replace(COMPLETED, "not-a-date"), PAYMENT.replace(COMPLETED, "10000-01-01T00:00:00Z"),
			PAYMENT.replace(COMPLETED, "2026-12-07T12:00:01.123456789+09:00"), PAYMENT + "{}")
			.map(body -> Arguments.of(Operation.PAY, body));
		Stream<Arguments> query = Stream.of(QUERY.replace("SALARY", "PREMIUM"), QUERY.replace("salary:31", "salary:32"),
			QUERY.replace("\"failureCode\":null", "\"failureCode\":\"FAILED\""),
			QUERY.replace("\"failureCode\":null,", ""), QUERY.replace(COMPLETED, "2026-12-07T11:59:59+09:00"))
			.map(body -> Arguments.of(Operation.FIND, body));
		Stream<Arguments> resolution = Stream.of(RETRY.replace("\"attemptNumber\":1", "\"attemptNumber\":2"),
			RETRY.replace("\"nextAttemptNumber\":2", "\"nextAttemptNumber\":3"),
			RETRY.replace("\"nextAttemptNumber\":2,", ""), RETRY.replace("\"payment\":null", "\"payment\":{}"),
			RETRY.replace("RETRY_ALLOWED", "UNKNOWN"), RETRY.replace("\"payment\":null", "\"payment\":false"))
			.map(body -> Arguments.of(Operation.RESOLVE, body));
		return Stream.of(common, payment, query, resolution).flatMap(stream -> stream);
	}

	@ParameterizedTest
	@EnumSource(value = Operation.class, names = {"PAY", "RESOLVE"})
	@DisplayName("거절 응답의 오류 코드가 잘못된 JSON이면 확정 거절로 오인하지 않는다")
	void rejectsMalformedRejection(Operation operation) {
		server.reply(403, "{\"code\":true}");
		assertThatThrownBy(() -> call(operation)).isInstanceOf(WonbankCommunicationException.class);
	}

	private Object call(Operation operation) {
		return switch (operation) {
			case PAY -> client.pay(request(), SOURCE, DESTINATION);
			case FIND -> client.find(31L, 120000L, SOURCE, DESTINATION);
			case RESOLVE -> client.resolve(request(), SOURCE, DESTINATION);
		};
	}

	private static WonbankSalaryPaymentRequest request() {
		return new WonbankSalaryPaymentRequest(31L, "10", "5", EMPLOYER_GRANT, WORKER_GRANT, 120000L);
	}

	private static void assertPayment(WonbankSalaryPaymentResult result) {
		assertThat(result.workAssignmentId()).isEqualTo(31L);
		assertThat(result.transactionRef()).isEqualTo(TRANSACTION);
		assertThat(result.employerAccountRef()).isEqualTo(SOURCE);
		assertThat(result.workerAccountRef()).isEqualTo(DESTINATION);
		assertThat(result.amount()).isEqualTo(120000L);
		assertThat(result.currency()).isEqualTo("KRW");
		assertThat(result.completedAt()).isEqualTo(OffsetDateTime.parse(COMPLETED));
	}

	private static void assertHeaders(WonbankHttpFixture.Request request, String method, String path) {
		assertThat(request.method()).isEqualTo(method);
		assertThat(request.path()).isEqualTo(path);
		assertThat(request.authorization()).isEqualTo("Bearer " + WonbankHttpFixture.TOKEN);
		assertThat(request.accept()).isEqualTo("application/json");
		assertThat(request.cookie()).isNull();
		if ("POST".equals(method)) assertThat(request.contentType()).isEqualTo("application/json");
	}

	private enum Operation { PAY, FIND, RESOLVE }
}
