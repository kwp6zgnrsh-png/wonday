package com.wonday.farm.banking.onewon.client;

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

import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.member.identity.NationalityType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("농업 원뱅킹 1원 인증 클라이언트 단위 테스트")
class WonbankOneWonClientTest {

	private static final String PATH = "/api/internal/one-won-verifications";

	private static final String VERIFICATION = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String ACCOUNT = "11111111-2222-4333-8444-555555555555";

	private static final String OTHER_VERIFICATION = "66666666-7777-4888-8999-000000000000";

	private static final String START_KEY = "start-test-001";
	private static final String CONFIRM_KEY = "confirm-test-001";

	private static final String START_SUCCESS = """
		{
		  "verificationRef": "%s",
		  "status": "PENDING",
		  "createdAt": "2026-12-07T12:00:00+09:00",
		  "expiresAt": "2026-12-07T12:10:00+09:00"
		}
		""".formatted(VERIFICATION);

	private static final String CONFIRM_SUCCESS = """
		{
		  "verificationRef": "%s",
		  "status": "VERIFIED",
		  "linkId": 7,
		  "accountRef": "%s",
		  "verifiedAt": "2026-12-07T12:01:00+09:00"
		}
		""".formatted(VERIFICATION, ACCOUNT);

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;
	private WonbankOneWonClient client;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();
		client = new WonbankOneWonClient(http, objectMapper);
	}

	@Test
	@DisplayName("인증 시작 요청과 멱등성 키를 전송하고 대기 결과를 반환한다")
	void startsVerification() {
		stubResponse(201, START_SUCCESS);

		WonbankOneWonStartResponse result = client.start(startRequest(), START_KEY);

		assertThat(result.verificationRef()).isEqualTo(VERIFICATION);
		assertThat(result.status()).isEqualTo("PENDING");
		assertThat(result.createdAt()).isEqualTo(OffsetDateTime.parse("2026-12-07T12:00:00+09:00"));
		assertThat(result.expiresAt()).isEqualTo(OffsetDateTime.parse("2026-12-07T12:10:00+09:00"));

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), bodyCaptor.capture(), eq(START_KEY));

		JsonNode body = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(body.size()).isEqualTo(7);
		assertThat(body.get("externalMemberId").asString()).isEqualTo("42");
		assertThat(body.get("name").asString()).isEqualTo("테스트 회원");
		assertThat(body.get("nationalityType").asString()).isEqualTo("DOMESTIC");
		assertThat(body.get("phone").asString()).isEqualTo("01012345678");
		assertThat(body.get("identityNumber").asString()).isEqualTo("0000000000000");
		assertThat(body.get("bankCode").asString()).isEqualTo("020");
		assertThat(body.get("accountNumber").asString()).isEqualTo("1002123456789");
	}

	@Test
	@DisplayName("인증번호의 앞자리 0을 유지하고 해당 인증의 완료 결과를 반환한다")
	void confirmsVerification() {
		stubResponse(200, CONFIRM_SUCCESS);

		WonbankOneWonConfirmResponse result = client.confirm(VERIFICATION, confirmRequest(), CONFIRM_KEY);

		assertThat(result.verificationRef()).isEqualTo(VERIFICATION);
		assertThat(result.status()).isEqualTo("VERIFIED");
		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH + "/" + VERIFICATION + "/confirm"), bodyCaptor.capture(), eq(CONFIRM_KEY));

		JsonNode body = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(body.size()).isEqualTo(2);
		assertThat(body.get("externalMemberId").asString()).isEqualTo("42");
		assertThat(body.get("code").asString()).isEqualTo("001234");
	}

	@Test
	@DisplayName("인증번호 불일치는 남은 입력 횟수와 함께 반환한다")
	void preservesRemainingAttemptsOnMismatch() {
		stubResponse(403, """
			{
			  "code": "INVALID_VERIFICATION_CODE",
			  "message": "원격 메시지는 사용하지 않음",
			  "remainingAttempts": 3
			}
			""");

		assertThatThrownBy(() -> client.confirm(VERIFICATION, confirmRequest(), CONFIRM_KEY)).isInstanceOfSatisfying(
			WonbankOneWonException.class, exception -> {
				assertThat(exception.getReason()).isEqualTo(Reason.INVALID_CODE);
				assertThat(exception.getRemainingAttempts()).isEqualTo(3);
				assertThat(exception.getMessage()).doesNotContain("원격 메시지는 사용하지 않음");
			});
	}

	@ParameterizedTest(name = "상태={0}, 코드={1}")
	@MethodSource("rejectedResponses")
	@DisplayName("원뱅킹 거절 응답을 농업의 인증 오류 사유로 변환한다")
	void mapsRejectedResponses(int status, String code, Reason expected) {
		stubResponse(status, """
			{"code":"%s","message":"원격 오류"}
			""".formatted(code));

		assertThatThrownBy(() -> client.confirm(VERIFICATION, confirmRequest(), CONFIRM_KEY)).isInstanceOfSatisfying(
			WonbankOneWonException.class, exception -> assertThat(exception.getReason()).isEqualTo(expected));
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(401, "INVALID_SERVICE_TOKEN", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", Reason.AUTHENTICATION_FAILED),
			Arguments.of(403, "CUSTOMER_UNAVAILABLE", Reason.NOT_AUTHORIZED),
			Arguments.of(400, "INVALID_REQUEST", Reason.INVALID_REQUEST),
			Arguments.of(404, "RESOURCE_NOT_FOUND", Reason.NOT_FOUND),
			Arguments.of(409, "ONE_WON_ALREADY_PENDING", Reason.CONFLICT),
			Arguments.of(409, "EXTERNAL_MEMBER_ALREADY_LINKED", Reason.CONFLICT),
			Arguments.of(409, "ONE_WON_ALREADY_VERIFIED", Reason.CONFLICT),
			Arguments.of(409, "MEMBER_LINK_CHANGED", Reason.CONFLICT),
			Arguments.of(410, "ONE_WON_EXPIRED", Reason.EXPIRED),
			Arguments.of(429, "ONE_WON_ATTEMPTS_EXCEEDED", Reason.LOCKED),
			Arguments.of(503, "ONE_WON_UNAVAILABLE", Reason.UNAVAILABLE),
			Arguments.of(403, "UNKNOWN_CODE", Reason.UNAVAILABLE));
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidConfirmResponses")
	@DisplayName("다른 인증 결과나 잘못된 성공 응답은 거절한다")
	void rejectsInvalidConfirmResponse(String description, String payload) {
		stubResponse(200, payload);

		assertThatThrownBy(() -> client.confirm(VERIFICATION, confirmRequest(), CONFIRM_KEY)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	static Stream<Arguments> invalidConfirmResponses() {
		return Stream.of(Arguments.of("다른 인증 참조값", CONFIRM_SUCCESS.replace(VERIFICATION, OTHER_VERIFICATION)),
			Arguments.of("미완료 상태", CONFIRM_SUCCESS.replace("\"VERIFIED\"", "\"PENDING\"")),
			Arguments.of("문자열 연결 ID", CONFIRM_SUCCESS.replace("\"linkId\": 7", "\"linkId\": \"7\"")),
			Arguments.of("소수 연결 ID", CONFIRM_SUCCESS.replace("\"linkId\": 7", "\"linkId\": 7.0")),
			Arguments.of("연결 ID 범위 초과", CONFIRM_SUCCESS.replace("\"linkId\": 7", "\"linkId\": 9223372036854775808")),
			Arguments.of("0인 연결 ID", CONFIRM_SUCCESS.replace("\"linkId\": 7", "\"linkId\": 0")),
			Arguments.of("잘못된 계좌 참조값", CONFIRM_SUCCESS.replace(ACCOUNT, "invalid-account")),
			Arguments.of("중복 필드", CONFIRM_SUCCESS.replace("\"linkId\": 7", "\"linkId\": 7, \"linkId\": 7")),
			Arguments.of("추가 JSON 문서", CONFIRM_SUCCESS + "{}"), Arguments.of("배열", "[]"),
			Arguments.of("잘못된 JSON", "{"));
	}

	@Test
	@DisplayName("인증 시작 응답의 만료 시각이 생성 시각보다 빠르면 거절한다")
	void rejectsInvalidExpiration() {
		stubResponse(201, START_SUCCESS.replace("2026-12-07T12:10:00+09:00", "2026-12-07T11:59:00+09:00"));

		assertThatThrownBy(() -> client.start(startRequest(), START_KEY)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	@Test
	@DisplayName("통신 시간 초과는 자동 재전송하지 않고 호출자에게 전달한다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(anyString(), anyString(), anyString())).thenThrow(timeout);

		assertThatThrownBy(() -> client.start(startRequest(), START_KEY)).isSameAs(timeout);

		verify(http, times(1)).post(eq(PATH), anyString(), eq(START_KEY));
	}

	private WonbankOneWonStartRequest startRequest() {
		// 실사용자의 정보가 아닌 합성 테스트 데이터다.
		return new WonbankOneWonStartRequest("42", "테스트 회원", NationalityType.DOMESTIC, "01012345678", "0000000000000",
			"020", "1002123456789");
	}

	private WonbankOneWonConfirmRequest confirmRequest() {
		return new WonbankOneWonConfirmRequest("42", "001234");
	}

	@Test
	@DisplayName("인증 복구는 회원 ID만 전송하고 기존 성공 결과를 검증한다")
	void recoversConfirmationWithoutSendingCode() {
		stubResponse(200, recoveryPayload("VERIFIED", CONFIRM_SUCCESS));
		WonbankOneWonRecoveryResponse result = client.recover(VERIFICATION, 42L);
		assertThat(result.status()).isEqualTo(WonbankOneWonRecoveryResponse.Status.VERIFIED);
		assertThat(result.confirmation().accountRef()).isEqualTo(ACCOUNT);
		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
		verify(http).post(eq(PATH + "/" + VERIFICATION + "/resolve"), body.capture(), anyString());
		assertThat(objectMapper.readTree(body.getValue()).propertyNames()).containsExactly("externalMemberId");
		assertThat(objectMapper.readTree(body.getValue()).get("externalMemberId").asString()).isEqualTo("42");
	}

	@ParameterizedTest
	@MethodSource("invalidRecoveryPayloads")
	@DisplayName("인증 복구의 잘못된 참조값·상태·성공 결과·만료 시각은 반영하지 않는다")
	void rejectsInvalidRecoveryPayloads(String payload) {
		stubResponse(200, payload);
		assertThatThrownBy(() -> client.recover(VERIFICATION, 42L)).isInstanceOf(WonbankCommunicationException.class);
	}

	static Stream<String> invalidRecoveryPayloads() {
		String valid = recoveryPayload("VERIFIED", CONFIRM_SUCCESS);
		return Stream.of("{}", valid + "{}", valid.replace(VERIFICATION, OTHER_VERIFICATION),
			recoveryPayload("VERIFIED", "null"), recoveryPayload("EXPIRED", CONFIRM_SUCCESS),
			recoveryPayload("UNKNOWN", "null"), valid.replace("2026-12-07T12:10:00+09:00", "2026-12-07T12:00:00+09:00"),
			valid.replace("\"linkId\": 7", "\"linkId\": 7.5"), valid.replace("\"linkId\": 7", "\"linkId\": 7, \"linkId\": 7"));
	}

	private static String recoveryPayload(String status, String confirmation) {
		return """
			{"verificationRef":"%s","status":"%s","expiresAt":"2026-12-07T12:10:00+09:00","confirmation":%s}
			""".formatted(VERIFICATION, status, confirmation);
	}

	private void stubResponse(int status, String body) {
		when(http.post(anyString(), anyString(), anyString())).thenReturn(new WonbankHttpResponse(status, body));
	}
}