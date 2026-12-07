package com.wonday.farm.banking.accountlink.client;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.client.WonbankHttpResponse;
import com.wonday.farm.banking.exception.WonbankCommunicationException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("농업 원뱅킹 급여 계좌 동의 검증 클라이언트 단위 테스트")
class WonbankAccountGrantVerificationClientTest {

	private static final String PATH = "/api/internal/account-grants/verify";

	private static final String ACCOUNT = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String GRANT = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String CUSTOMER = "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	private static final String OTHER = "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb";

	private static final String CHECKED_AT = "2026-12-07T12:00:00+09:00";

	private static final String SUCCESS = """
		{
		  "linkId": 7,
		  "externalMemberId": "42",
		  "customerRef": "%s",
		  "accountRef": "%s",
		  "grantRef": "%s",
		  "scope": "SALARY_PAYMENT",
		  "consentVersion": "v1",
		  "expiresAt": null,
		  "checkedAt": "%s"
		}
		""".formatted(CUSTOMER, ACCOUNT, GRANT, CHECKED_AT);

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
	@DisplayName("급여 출금·수령 목적을 전송하고 일치하는 동의 검증 결과를 반환한다")
	void verifiesSalaryPurpose(Purpose purpose) {
		stubResponse(200, SUCCESS.replace("SALARY_PAYMENT", purpose.name()));

		WonbankAccountGrantVerificationResponse result = client.verify(request(purpose), 7L);

		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.externalMemberId()).isEqualTo("42");
		assertThat(result.customerRef()).isEqualTo(CUSTOMER);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);
		assertThat(result.scope()).isEqualTo(purpose);
		assertThat(result.consentVersion()).isEqualTo("v1");
		assertThat(result.expiresAt()).isNull();
		assertThat(result.checkedAt()).isEqualTo(OffsetDateTime.parse(CHECKED_AT));

		ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), bodyCaptor.capture());

		JsonNode body = objectMapper.readTree(bodyCaptor.getValue());

		assertThat(body.propertyNames()).containsExactlyInAnyOrder("externalMemberId", "accountRef", "grantRef",
			"scope");

		assertThat(body.get("externalMemberId").asString()).isEqualTo("42");
		assertThat(body.get("accountRef").asString()).isEqualTo(ACCOUNT);
		assertThat(body.get("grantRef").asString()).isEqualTo(GRANT);
		assertThat(body.get("scope").asString()).isEqualTo(purpose.name());
	}

	@Test
	@DisplayName("유효한 만료 시각이 있으면 해당 시각을 보존한다")
	void preservesExpiration() {
		String expiration = "2026-12-08T12:00:00+09:00";

		stubResponse(200, SUCCESS.replace("\"expiresAt\": null", "\"expiresAt\": \"" + expiration + "\""));

		WonbankAccountGrantVerificationResponse result = client.verify(request(Purpose.SALARY_PAYMENT), 7L);

		assertThat(result.expiresAt()).isEqualTo(OffsetDateTime.parse(expiration));
	}

	@Test
	@DisplayName("참조값의 UUID 대소문자 차이는 정규화해 동일하게 처리한다")
	void normalizesUuidCase() {
		stubResponse(200,
			SUCCESS.replace(ACCOUNT, ACCOUNT.toUpperCase(Locale.ROOT)).replace(GRANT, GRANT.toUpperCase(Locale.ROOT)));

		WonbankAccountGrantVerificationResponse result = client.verify(request(Purpose.SALARY_PAYMENT), 7L);

		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidResponses")
	@DisplayName("요청과 다르거나 저장할 수 없는 성공 응답은 거절한다")
	void rejectsInvalidSuccess(String description, String payload) {
		stubResponse(200, payload);

		assertThatThrownBy(() -> client.verify(request(Purpose.SALARY_PAYMENT), 7L)).isInstanceOfSatisfying(
			WonbankCommunicationException.class, exception -> assertThat(exception.getReason()).isEqualTo(
				WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	static Stream<Arguments> invalidResponses() {
		return Stream.of(Arguments.of("다른 원뱅킹 회원 연결", SUCCESS.replace("\"linkId\": 7", "\"linkId\": 8")),
			Arguments.of("다른 농업 회원", SUCCESS.replace("\"externalMemberId\": \"42\"", "\"externalMemberId\": \"43\"")),
			Arguments.of("다른 계좌", SUCCESS.replace(ACCOUNT, OTHER)),
			Arguments.of("다른 동의", SUCCESS.replace(GRANT, OTHER)),
			Arguments.of("다른 급여 목적", SUCCESS.replace("SALARY_PAYMENT", "SALARY_RECEIVE")),
			Arguments.of("보험 목적", SUCCESS.replace("SALARY_PAYMENT", "PREMIUM_PAYMENT")),
			Arguments.of("지원하지 않는 동의 버전", SUCCESS.replace("\"v1\"", "\"v2\"")),
			Arguments.of("문자열 연결 ID", SUCCESS.replace("\"linkId\": 7", "\"linkId\": \"7\"")),
			Arguments.of("소수 연결 ID", SUCCESS.replace("\"linkId\": 7", "\"linkId\": 7.0")),
			Arguments.of("연결 ID 범위 초과", SUCCESS.replace("\"linkId\": 7", "\"linkId\": 9223372036854775808")),
			Arguments.of("만료 필드 누락", SUCCESS.replace("\"expiresAt\": null,", "")), Arguments.of("검증 시점에 이미 만료",
				SUCCESS.replace("\"expiresAt\": null", "\"expiresAt\": \"2026-12-07T03:00:00Z\"")),
			Arguments.of("UTC 변환 후 DB 시각 범위 초과", SUCCESS.replace(CHECKED_AT, "9999-12-31T23:59:59-01:00")),
			Arguments.of("마이크로초보다 정밀한 시각", SUCCESS.replace(CHECKED_AT, "2026-12-07T12:00:00.123456789+09:00")),
			Arguments.of("잘못된 고객 참조값", SUCCESS.replace(CUSTOMER, "invalid-customer")),
			Arguments.of("중복 필드", SUCCESS.replace("\"linkId\": 7", "\"linkId\": 7, \"linkId\": 7")),
			Arguments.of("추가 JSON 문서", SUCCESS + "{}"), Arguments.of("배열", "[]"), Arguments.of("잘못된 JSON", "{"));
	}

	@ParameterizedTest(name = "상태={0}, 코드={1}")
	@MethodSource("rejectedResponses")
	@DisplayName("원뱅킹 거절 응답을 농업의 계좌 연결 오류로 변환한다")
	void mapsRejectedResponse(int remoteStatus, String remoteCode, HttpStatus expectedStatus, String expectedCode) {
		stubResponse(remoteStatus, """
			{"code":"%s","message":"원격 오류 원문"}
			""".formatted(remoteCode));

		assertThatThrownBy(() -> client.verify(request(Purpose.SALARY_PAYMENT), 7L)).isInstanceOfSatisfying(
			WonbankAccountLinkException.class, exception -> {
				assertThat(exception.getStatus()).isEqualTo(expectedStatus);
				assertThat(exception.getCode()).isEqualTo(expectedCode);
				assertThat(exception.getMessage()).doesNotContain("원격 오류 원문");
			});
	}

	static Stream<Arguments> rejectedResponses() {
		return Stream.of(
			Arguments.of(401, "INVALID_SERVICE_TOKEN", HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_AUTHENTICATION_FAILED"),
			Arguments.of(403, "SERVICE_ACCESS_DENIED", HttpStatus.SERVICE_UNAVAILABLE, "WONBANK_AUTHENTICATION_FAILED"),
			Arguments.of(403, "ACCOUNT_GRANT_NOT_AUTHORIZED", HttpStatus.FORBIDDEN,
				"WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED"),
			Arguments.of(400, "INVALID_REQUEST", HttpStatus.BAD_REQUEST, "INVALID_WONBANK_ACCOUNT_INFORMATION"),
			Arguments.of(503, "SERVICE_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
				"WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE"),
			Arguments.of(403, "UNKNOWN_CODE", HttpStatus.SERVICE_UNAVAILABLE,
				"WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE"));
	}

	@Test
	@DisplayName("통신 시간 초과는 추가 검증 요청 없이 그대로 전달한다")
	void propagatesTimeoutWithoutRetry() {
		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(http.post(eq(PATH), anyString())).thenThrow(timeout);

		assertThatThrownBy(() -> client.verify(request(Purpose.SALARY_PAYMENT), 7L)).isSameAs(timeout);

		verify(http, times(1)).post(eq(PATH), anyString());
	}

	private WonbankAccountGrantVerificationRequest request(Purpose purpose) {
		return new WonbankAccountGrantVerificationRequest("42", ACCOUNT, GRANT, purpose);
	}

	private void stubResponse(int status, String body) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(status, body));
	}
}