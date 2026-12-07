package com.wonday.farm.banking.onewon.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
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
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.banking.testsupport.WonbankHttpFixture;
import com.wonday.farm.member.identity.NationalityType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@DisplayName("농업 1원 인증 클라이언트 실제 HTTP 계약 통합 테스트")
class WonbankOneWonHttpIntegrationTest {

	private static final String REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";
	private static final String ACCOUNT = "11111111-2222-4333-8444-555555555555";
	private static final String PATH = "/api/internal/one-won-verifications";
	private static final String CREATED = "2026-12-07T12:00:00+09:00";
	private static final String EXPIRES = "2026-12-07T12:10:00+09:00";
	private static final String VERIFIED = "2026-12-07T12:01:00+09:00";
	private static final String START = """
		{"verificationRef":"%s","status":"PENDING","createdAt":"%s","expiresAt":"%s"}
		""".formatted(REF, CREATED, EXPIRES);
	private static final String CONFIRM = """
		{"verificationRef":"%s","status":"VERIFIED","linkId":7,"accountRef":"%s","verifiedAt":"%s"}
		""".formatted(REF, ACCOUNT, VERIFIED);

	private final ObjectMapper mapper = new ObjectMapper();
	private WonbankHttpFixture server;
	private WonbankOneWonClient client;

	@BeforeEach
	void setUp() throws Exception {
		server = new WonbankHttpFixture();
		client = new WonbankOneWonClient(server.client(), mapper);
	}

	@AfterEach
	void closeServer() throws Exception {
		server.close();
	}

	@Test
	@DisplayName("시작 요청은 테스트 식별정보와 계좌번호를 UTF-8 JSON으로 전송하고 멱등성 키를 유지한다")
	void startsOverHttp() throws Exception {
		server.reply(201, START);
		WonbankOneWonStartRequest input = new WonbankOneWonStartRequest("5", "인증 테스트", NationalityType.DOMESTIC,
			"01012345678", "1111111111111", "020", "1002-123-456789");
		WonbankOneWonStartResponse result = client.start(input, "start-http-001");
		assertThat(result.verificationRef()).isEqualTo(REF);
		assertThat(result.status()).isEqualTo("PENDING");
		assertThat(result.createdAt()).isEqualTo(OffsetDateTime.parse(CREATED));
		assertThat(result.expiresAt()).isEqualTo(OffsetDateTime.parse(EXPIRES));
		WonbankHttpFixture.Request sent = assertRequest(PATH, "start-http-001");
		assertThat(mapper.readTree(sent.body())).isEqualTo(mapper.valueToTree(input));
	}

	@Test
	@DisplayName("확인 요청의 UUID를 정규화하고 코드와 동일 확인 키를 전송한다")
	void confirmsOverHttp() throws Exception {
		server.reply(200, CONFIRM);
		WonbankOneWonConfirmResponse result = client.confirm(REF.toUpperCase(), confirmRequest(), "confirm-http-001");
		assertThat(result.verificationRef()).isEqualTo(REF);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.verifiedAt()).isEqualTo(OffsetDateTime.parse(VERIFIED));
		WonbankHttpFixture.Request sent = assertRequest(PATH + "/" + REF + "/confirm", "confirm-http-001");
		assertThat(mapper.readTree(sent.body())).isEqualTo(mapper.valueToTree(confirmRequest()));
	}

	@Test
	@DisplayName("응답 유실 복구는 회원 ID와 고정 키를 전송하고 기존 성공의 연결 근거를 회수한다")
	void recoversConfirmedVerification() throws Exception {
		server.reply(200, recovery("VERIFIED", CONFIRM));
		WonbankOneWonRecoveryResponse result = client.recover(REF.toUpperCase(), 5L);
		assertThat(result.status()).isEqualTo(WonbankOneWonRecoveryResponse.Status.VERIFIED);
		assertThat(result.confirmation()).isNotNull();
		assertThat(java.util.Objects.requireNonNull(result.confirmation()).linkId()).isEqualTo(7L);
		WonbankHttpFixture.Request sent = assertRequest(PATH + "/" + REF + "/resolve", "one-won-resolve:" + REF);
		JsonNode body = mapper.readTree(sent.body());
		assertThat(body.get("externalMemberId").asString()).isEqualTo("5");
		assertThat(body.size()).isEqualTo(1);
	}

	@ParameterizedTest
	@EnumSource(value = WonbankOneWonRecoveryResponse.Status.class, names = {"PENDING", "EXPIRED", "LOCKED", "CANCELLED"})
	@DisplayName("미완료·종료 복구 상태는 회원 연결 성공으로 바꾸지 않는다")
	void recoversWithoutConfirmation(WonbankOneWonRecoveryResponse.Status status) {
		server.reply(200, recovery(status.name(), "null"));
		WonbankOneWonRecoveryResponse result = client.recover(REF, 5L);
		assertThat(result.status()).isEqualTo(status);
		assertThat(result.confirmation()).isNull();
	}

	@ParameterizedTest
	@CsvSource({"401,INVALID_SERVICE_TOKEN,AUTHENTICATION_FAILED,-1", "403,INVALID_SERVICE_TOKEN,AUTHENTICATION_FAILED,-1",
		"403,SERVICE_ACCESS_DENIED,AUTHENTICATION_FAILED,-1", "403,INVALID_VERIFICATION_CODE,INVALID_CODE,2",
		"410,ONE_WON_EXPIRED,EXPIRED,0", "429,ONE_WON_ATTEMPTS_EXCEEDED,LOCKED,0",
		"400,INVALID_REQUEST,INVALID_REQUEST,-1", "404,RESOURCE_NOT_FOUND,NOT_FOUND,-1",
		"403,ACCESS_DENIED,NOT_AUTHORIZED,-1", "403,CUSTOMER_UNAVAILABLE,NOT_AUTHORIZED,-1",
		"409,ONE_WON_ALREADY_PENDING,CONFLICT,-1", "409,REQUEST_CONFLICT,CONFLICT,-1",
		"409,MEMBER_LINK_CHANGED,CONFLICT,-1", "409,UNKNOWN,UNAVAILABLE,-1", "503,UNAVAILABLE,UNAVAILABLE,-1"})
	@DisplayName("확인 HTTP 오류는 인증 실패·만료·잠금·재시도 가능 장애로 구분한다")
	void mapsConfirmationErrors(int status, String code, Reason expected, int remaining) {
		server.reply(status, "{\"code\":\"" + code + "\",\"remainingAttempts\":" + remaining
			+ ",\"message\":\"remote-private-message\"}");
		assertThatThrownBy(() -> client.confirm(REF, confirmRequest(), "confirm-http-001"))
			.isInstanceOfSatisfying(WonbankOneWonException.class, error -> {
				assertThat(error.getReason()).isEqualTo(expected);
				assertThat(error.getMessage()).doesNotContain("remote-private-message");
				if (remaining >= 0) assertThat(error.getRemainingAttempts()).isEqualTo(remaining);
			});
		assertThat(server.calls()).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("invalidPayloads")
	@DisplayName("성공 HTTP 상태라도 잘못된 인증 대상과 JSON은 연결 성공으로 반영하지 않는다")
	void rejectsInvalidPayload(Operation operation, String body) {
		server.reply(operation == Operation.START ? 201 : 200, body);
		assertThatThrownBy(() -> call(operation)).isInstanceOfSatisfying(WonbankCommunicationException.class,
			error -> assertThat(error.getReason()).isEqualTo(WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	static Stream<Arguments> invalidPayloads() {
		Stream<Arguments> common = Stream.of(Operation.values()).flatMap(operation ->
			Stream.of("{}", "[]", "null", "{", "{}{}").map(body -> Arguments.of(operation, body)));
		Stream<Arguments> start = Stream.of(START.replace("PENDING", "VERIFIED"), START.replace(REF, "1-1-1-1-1"),
			START.replace(EXPIRES, CREATED), START.replace(CREATED, "invalid"), START + "{}",
			START.replace("\"status\":\"PENDING\"", "\"status\":\"PENDING\",\"status\":\"PENDING\""))
			.map(body -> Arguments.of(Operation.START, body));
		Stream<Arguments> confirm = Stream.of(CONFIRM.replace(REF, ACCOUNT), CONFIRM.replace(ACCOUNT, "invalid"),
			CONFIRM.replace("VERIFIED", "PENDING"), CONFIRM.replace("\"linkId\":7", "\"linkId\":7.5"),
			CONFIRM.replace("\"linkId\":7", "\"linkId\":0"), CONFIRM.replace("\"linkId\":7", "\"linkId\":9223372036854775808"),
			CONFIRM.replace(VERIFIED, "invalid"))
			.map(body -> Arguments.of(Operation.CONFIRM, body));
		Stream<Arguments> recover = Stream.of(recovery("VERIFIED", "null"), recovery("PENDING", CONFIRM),
			recovery("UNKNOWN", "null"), recovery("VERIFIED", CONFIRM.replace(VERIFIED, EXPIRES)),
			recovery("VERIFIED", CONFIRM.replace(REF, ACCOUNT)), recovery("EXPIRED", "null").replace(REF, ACCOUNT),
			recovery("PENDING", "null").replace("\"confirmation\":null,", ""),
			recovery("PENDING", "null").replace(EXPIRES, "2026-12-07T12:10:00.123456789+09:00"))
			.map(body -> Arguments.of(Operation.RECOVER, body));
		return Stream.of(common, start, confirm, recover).flatMap(stream -> stream);
	}

	@ParameterizedTest
	@CsvSource({"null", "-1", "2.5", "\"2\"", "2147483648", "true"})
	@DisplayName("틀린 코드 응답의 남은 횟수가 잘못되면 횟수를 임의 보정하지 않는다")
	void rejectsMalformedRemainingAttempts(String remaining) {
		server.reply(403, "{\"code\":\"INVALID_VERIFICATION_CODE\",\"remainingAttempts\":" + remaining + "}");
		assertThatThrownBy(() -> client.confirm(REF, confirmRequest(), "confirm-http-001"))
			.isInstanceOf(WonbankCommunicationException.class);
	}

	private Object call(Operation operation) {
		return switch (operation) {
			case START -> client.start(new WonbankOneWonStartRequest("5", "인증 테스트", NationalityType.DOMESTIC,
				"01012345678", "1111111111111", "020", "1002-123-456789"), "start-http-001");
			case CONFIRM -> client.confirm(REF, confirmRequest(), "confirm-http-001");
			case RECOVER -> client.recover(REF, 5L);
		};
	}

	private WonbankHttpFixture.Request assertRequest(String path, String key) throws Exception {
		WonbankHttpFixture.Request request = server.takeRequest();
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.path()).isEqualTo(path);
		assertThat(request.idempotencyKey()).isEqualTo(key);
		assertThat(request.authorization()).isEqualTo("Bearer " + WonbankHttpFixture.TOKEN);
		assertThat(request.accept()).isEqualTo("application/json");
		assertThat(request.contentType()).isEqualTo("application/json");
		assertThat(request.cookie()).isNull();
		return request;
	}

	private static WonbankOneWonConfirmRequest confirmRequest() {
		return new WonbankOneWonConfirmRequest("5", "123456");
	}

	private static String recovery(String status, String confirmation) {
		return "{\"verificationRef\":\"" + REF + "\",\"status\":\"" + status
			+ "\",\"confirmation\":" + confirmation + ",\"expiresAt\":\"" + EXPIRES + "\"}";
	}

	private enum Operation { START, CONFIRM, RECOVER }
}
