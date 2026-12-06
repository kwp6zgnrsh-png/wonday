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
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banklink.WonbankAccountLinkException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 동의 검증 클라이언트 단위 테스트")
class WonbankAccountGrantVerificationClientTest {

	private static final String PATH = "/api/internal/account-grants/verify";

	private static final String MEMBER_ID = "42";

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String OTHER_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String SUCCESS = """
		{
		  "linkId": 1,
		  "externalMemberId": "42",
		  "customerRef": "11111111-1111-4111-8111-111111111111",
		  "accountRef": "22222222-2222-4222-8222-222222222222",
		  "grantRef": "33333333-3333-4333-8333-333333333333",
		  "scope": "PAYOUT_RECEIVE",
		  "consentVersion": "v1",
		  "expiresAt": null,
		  "checkedAt": "2026-12-06T02:15:47.391744+09:00"
		}
		""";

	@Mock
	private WonbankHttpClient http;

	private ObjectMapper objectMapper;

	private WonbankAccountGrantVerificationClient client;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();

		client = new WonbankAccountGrantVerificationClient(http, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(Purpose.class)
	@DisplayName("용도별 검증 요청을 전송하고 일치하는 성공 응답을 반환한다")
	void verifiesGrant(Purpose purpose) throws Exception {
		String payload = SUCCESS.replace("PAYOUT_RECEIVE", purpose.name());

		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(200, payload));

		WonbankAccountGrantVerificationResponse response = client.verify(request(purpose), 1L, CUSTOMER_REF);

		assertThat(response.linkId()).isEqualTo(1L);
		assertThat(response.externalMemberId()).isEqualTo(MEMBER_ID);
		assertThat(response.customerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.grantRef()).isEqualTo(GRANT_REF);
		assertThat(response.scope()).isEqualTo(purpose);
		assertThat(response.consentVersion()).isEqualTo("v1");
		assertThat(response.expiresAt()).isNull();
		assertThat(response.checkedAt()).isEqualTo(OffsetDateTime.parse("2026-12-06T02:15:47.391744+09:00"));

		ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), body.capture());

		JsonNode sent = objectMapper.readTree(body.getValue());

		assertThat(sent.size()).isEqualTo(4);
		assertThat(sent.get("externalMemberId").asString()).isEqualTo(MEMBER_ID);
		assertThat(sent.get("accountRef").asString()).isEqualTo(ACCOUNT_REF);
		assertThat(sent.get("grantRef").asString()).isEqualTo(GRANT_REF);
		assertThat(sent.get("scope").asString()).isEqualTo(purpose.name());

		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("유효한 만료 시각을 응답에서 읽는다")
	void readsExpiration() {
		String payload = SUCCESS.replace("\"expiresAt\": null", "\"expiresAt\": \"2026-12-07T02:15:47.391744+09:00\"");

		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(200, payload));

		WonbankAccountGrantVerificationResponse response = client.verify(request(), 1L, CUSTOMER_REF);

		assertThat(response.expiresAt()).isEqualTo(OffsetDateTime.parse("2026-12-07T02:15:47.391744+09:00"));
	}

	@ParameterizedTest
	@MethodSource("mismatchedResponses")
	@DisplayName("성공 응답이어도 요청 또는 저장된 회원 연결과 다르면 거절한다")
	void rejectsMismatchedResponse(String payload) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(200, payload));

		assertInvalidResponse();
	}

	static Stream<Arguments> mismatchedResponses() {
		return Stream.of(Arguments.of(SUCCESS.replace("\"linkId\": 1", "\"linkId\": 2")),
			Arguments.of(SUCCESS.replace("\"externalMemberId\": \"42\"", "\"externalMemberId\": \"43\"")),
			Arguments.of(SUCCESS.replace(CUSTOMER_REF, OTHER_REF)),
			Arguments.of(SUCCESS.replace(ACCOUNT_REF, OTHER_REF)), Arguments.of(SUCCESS.replace(GRANT_REF, OTHER_REF)),
			Arguments.of(SUCCESS.replace("PAYOUT_RECEIVE", "PREMIUM_PAYMENT")));
	}

	@ParameterizedTest
	@MethodSource("invalidResponses")
	@DisplayName("형식·필수 필드·버전·시각이 잘못된 성공 응답을 거절한다")
	void rejectsInvalidResponse(String payload) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(200, payload));

		assertInvalidResponse();
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of(""), Arguments.of("{"), Arguments.of("null"), Arguments.of("[]"),
			Arguments.of(SUCCESS + "{}"),
			Arguments.of(SUCCESS.replace("\"linkId\": 1", "\"linkId\": 1, \"linkId\": 1")),
			Arguments.of(SUCCESS.replace("\"linkId\": 1", "\"linkId\": \"1\"")),
			Arguments.of(SUCCESS.replace("\"linkId\": 1", "\"linkId\": 0")),
			Arguments.of(SUCCESS.replace("\"linkId\": 1", "\"linkId\": 9223372036854775808")),
			Arguments.of(SUCCESS.replace("\"externalMemberId\": \"42\"", "\"externalMemberId\": 42")),
			Arguments.of(SUCCESS.replace(CUSTOMER_REF, "invalid")),
			Arguments.of(SUCCESS.replace("PAYOUT_RECEIVE", "ACCOUNT_VERIFY")),
			Arguments.of(SUCCESS.replace("\"consentVersion\": \"v1\"", "\"consentVersion\": \"v2\"")),
			Arguments.of(SUCCESS.replace("\"expiresAt\": null,", "")),
			Arguments.of(SUCCESS.replace("\"expiresAt\": null", "\"expiresAt\": 123")),
			Arguments.of(SUCCESS.replace("\"expiresAt\": null", "\"expiresAt\": \"2026-12-06T02:15:47.391744+09:00\"")),
			Arguments.of(SUCCESS.replace("2026-12-06T02:15:47.391744+09:00", "invalid")),
			Arguments.of(SUCCESS.replace("2026-12-06T02:15:47.391744+09:00", "2026-12-06T02:15:47.391744123+09:00")),
			Arguments.of(SUCCESS.replace("2026-12-06T02:15:47.391744+09:00", "0999-12-31T00:00:00Z")));
	}

	@ParameterizedTest
	@MethodSource("rejectedResponses")
	@DisplayName("원뱅킹 오류를 사용자 권한 오류와 서버 설정 오류로 구분한다")
	void mapsRejectedResponse(int status, String code, HttpStatus expectedStatus, String expectedCode) {
		String payload = """
			{
			  "code": "%s",
			  "message": "원본 오류 메시지"
			}
			""".formatted(code);

		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, payload));

		assertThatThrownBy(() -> client.verify(request(), 1L, CUSTOMER_REF)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(expectedStatus);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
				assertThat(exception.getMessage()).doesNotContain("원본 오류 메시지");
			});

		verify(http, times(1)).post(eq(PATH), anyString());
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(Arguments.of(403, "ACCOUNT_GRANT_NOT_AUTHORIZED", HttpStatus.FORBIDDEN,
				"WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED"),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_AUTHENTICATION_FAILED"),
			Arguments.of(400, "INVALID_REQUEST", HttpStatus.BAD_REQUEST, "INVALID_WONBANK_ACCOUNT_INFORMATION"),
			Arguments.of(403, "UNKNOWN_CODE", HttpStatus.SERVICE_UNAVAILABLE,
				"WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE"));
	}

	@ParameterizedTest
	@ValueSource(ints = {201, 302, 401, 404, 409, 429, 500, 503})
	@DisplayName("인증 실패와 예상하지 않은 상태는 본문을 신뢰하지 않고 처리한다")
	void rejectsUnexpectedStatus(int status) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, "not-json"));

		String expectedCode =
			status == 401 ? "WONBANK_AUTHENTICATION_FAILED" : "WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE";

		assertThatThrownBy(() -> client.verify(request(), 1L, CUSTOMER_REF)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
			});
	}

	@Test
	@DisplayName("오류 응답도 JSON 형식이 잘못되면 통신 응답 오류로 처리한다")
	void rejectsMalformedErrorResponse() {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(403, "{"));

		assertInvalidResponse();
	}

	@Test
	@DisplayName("시간 초과를 그대로 전달하고 자동 재시도하지 않는다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException failure = new WonbankCommunicationException(Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(failure);

		assertThatThrownBy(() -> client.verify(request(), 1L, CUSTOMER_REF)).isSameAs(failure);

		verify(http, times(1)).post(eq(PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("잘못된 기대 회원 연결 정보는 HTTP 호출 전에 거절한다")
	void rejectsInvalidExpectedLink() {
		assertThatThrownBy(() -> client.verify(request(), 0L, CUSTOMER_REF)).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(() -> client.verify(request(), 1L, "invalid")).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(http);
	}

	@Test
	@DisplayName("요청과 응답의 문자열 표현에 참조값을 남기지 않는다")
	void redactsReferenceValues() {
		WonbankAccountGrantVerificationResponse response = new WonbankAccountGrantVerificationResponse(1L, MEMBER_ID,
			CUSTOMER_REF, ACCOUNT_REF, GRANT_REF, Purpose.PAYOUT_RECEIVE, "v1", null,
			OffsetDateTime.parse("2026-12-06T02:15:47.391744+09:00"));

		assertThat(request().toString()).isEqualTo("WonbankAccountGrantVerificationRequest[REDACTED]");

		assertThat(response.toString()).isEqualTo("WonbankAccountGrantVerificationResponse[REDACTED]");
	}

	private WonbankAccountGrantVerificationRequest request() {
		return request(Purpose.PAYOUT_RECEIVE);
	}

	private WonbankAccountGrantVerificationRequest request(Purpose purpose) {
		return new WonbankAccountGrantVerificationRequest(MEMBER_ID, ACCOUNT_REF, GRANT_REF, purpose);
	}

	private void assertInvalidResponse() {
		assertThatThrownBy(() -> client.verify(request(), 1L, CUSTOMER_REF)).isInstanceOfSatisfying(
			WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));
	}
}