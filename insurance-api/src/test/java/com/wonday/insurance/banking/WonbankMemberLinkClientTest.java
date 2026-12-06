package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.banklink.WonbankMemberLinkException;
import com.wonday.insurance.member.NationalityType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 회원 연결 클라이언트 단위 테스트")
class WonbankMemberLinkClientTest {

	private static final String PATH = "/api/internal/member-links";

	private static final String CUSTOMER_REF = "11111111-2222-4333-8444-555555555555";

	private static final String SUCCESS =
		"{\"linkId\":7," + "\"customerRef\":\"" + CUSTOMER_REF + "\"," + "\"serviceCode\":\"INSURANCE\","
			+ "\"externalMemberId\":\"123\"}";

	@Mock
	private WonbankHttpClient http;

	private final ObjectMapper objectMapper = new ObjectMapper();

	private WonbankMemberLinkClient client;

	@BeforeEach
	void setUp() {
		client = new WonbankMemberLinkClient(http, objectMapper);
	}

	@Test
	@DisplayName("보험 회원 정보를 정해진 JSON 필드로 전달하고 연결 응답을 반환한다")
	void sendsIdentityAndReadsResponse() {
		stub(200, SUCCESS);

		WonbankMemberLinkRequest request = request();

		WonbankMemberLinkResponse response = client.link(request);

		assertThat(response.linkId()).isEqualTo(7L);
		assertThat(response.customerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(response.serviceCode()).isEqualTo("INSURANCE");
		assertThat(response.externalMemberId()).isEqualTo("123");

		ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), payloadCaptor.capture());

		JsonNode payload = objectMapper.readTree(payloadCaptor.getValue());

		assertThat(payload.isObject()).isTrue();
		assertThat(payload.size()).isEqualTo(5);

		assertThat(payload.get("externalMemberId").isString()).isTrue();
		assertThat(payload.get("externalMemberId").asString()).isEqualTo("123");

		assertThat(payload.get("name").asString()).isEqualTo("테스트 회원");
		assertThat(payload.get("nationalityType").asString()).isEqualTo("DOMESTIC");
		assertThat(payload.get("phone").asString()).isEqualTo("01000000000");
		assertThat(payload.get("identityNumber").asString()).isEqualTo("0000000000000");

		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("외국인 회원의 국적 구분도 그대로 전달한다")
	void sendsForeignNationality() {
		stub(200, SUCCESS);

		WonbankMemberLinkRequest request = new WonbankMemberLinkRequest("123", "테스트 회원", NationalityType.FOREIGN,
			"01000000000", "0000000000000");

		client.link(request);

		ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);

		verify(http).post(eq(PATH), payloadCaptor.capture());

		JsonNode payload = objectMapper.readTree(payloadCaptor.getValue());

		assertThat(payload.get("nationalityType").asString()).isEqualTo("FOREIGN");
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("invalidSuccessResponses")
	@DisplayName("성공 상태여도 잘못된 연결 응답은 저장 가능한 결과로 반환하지 않는다")
	void rejectsInvalidSuccess(String scenario, String payload) {
		stub(200, payload);

		assertThatThrownBy(() -> client.link(request())).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	static Stream<Arguments> invalidSuccessResponses() {
		return Stream.of(
			Arguments.of("다른 보험 회원", SUCCESS.replace("\"externalMemberId\":\"123\"", "\"externalMemberId\":\"456\"")),
			Arguments.of("다른 서비스", SUCCESS.replace("\"serviceCode\":\"INSURANCE\"", "\"serviceCode\":\"FARM\"")),
			Arguments.of("0인 연결 ID", SUCCESS.replace("\"linkId\":7", "\"linkId\":0")),
			Arguments.of("음수 연결 ID", SUCCESS.replace("\"linkId\":7", "\"linkId\":-1")),
			Arguments.of("문자열 연결 ID", SUCCESS.replace("\"linkId\":7", "\"linkId\":\"7\"")),
			Arguments.of("소수 연결 ID", SUCCESS.replace("\"linkId\":7", "\"linkId\":7.0")),
			Arguments.of("long 범위 초과", SUCCESS.replace("\"linkId\":7", "\"linkId\":9223372036854775808")),
			Arguments.of("누락된 연결 ID", SUCCESS.replace("\"linkId\":7,", "")),
			Arguments.of("잘못된 고객 UUID", SUCCESS.replace(CUSTOMER_REF, "invalid")),
			Arguments.of("축약된 고객 UUID", SUCCESS.replace(CUSTOMER_REF, "1-1-1-1-1")),
			Arguments.of("null 고객 참조값", SUCCESS.replace("\"" + CUSTOMER_REF + "\"", "null")),
			Arguments.of("숫자로 반환된 회원 식별값", SUCCESS.replace("\"externalMemberId\":\"123\"", "\"externalMemberId\":123")),
			Arguments.of("중복 JSON 키", "{\"linkId\":8," + SUCCESS.substring(1)),
			Arguments.of("뒤에 추가된 JSON", SUCCESS + " {}"), Arguments.of("배열 응답", "[" + SUCCESS + "]"),
			Arguments.of("빈 객체", "{}"), Arguments.of("잘못된 JSON", "{"), Arguments.of("빈 본문", ""));
	}

	@ParameterizedTest(name = "원뱅킹 {0} / {1}")
	@CsvSource({"400, INVALID_REQUEST, 400, INVALID_WONBANK_MEMBER_INFORMATION",
		"403, CUSTOMER_UNAVAILABLE, 403, WONBANK_CUSTOMER_UNAVAILABLE",
		"404, CUSTOMER_MATCH_NOT_FOUND, 404, WONBANK_CUSTOMER_NOT_MATCHED",
		"409, EXTERNAL_MEMBER_ALREADY_LINKED, 409, WONBANK_MEMBER_ALREADY_LINKED"})
	@DisplayName("알려진 업무 거절은 상태와 오류 코드를 변환한다")
	void mapsKnownBusinessErrors(int remoteStatus, String remoteCode, int expectedStatus, String expectedCode) {
		stub(remoteStatus, "{\"code\":\"" + remoteCode + "\",\"message\":\"test\"}");

		assertThatThrownBy(() -> client.link(request())).isInstanceOfSatisfying(WonbankMemberLinkException.class,
			exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(expectedStatus);

				assertThat(exception.getCode()).isEqualTo(expectedCode);
			});
	}

	@Test
	@DisplayName("서버 토큰 인증 실패는 사용자 재로그인 401이 아닌 서비스 오류로 변환한다")
	void mapsServerAuthenticationFailure() {
		stub(401, "");

		assertThatThrownBy(() -> client.link(request())).isInstanceOfSatisfying(WonbankMemberLinkException.class,
			exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(503);

				assertThat(exception.getCode()).isEqualTo("WONBANK_AUTHENTICATION_FAILED");
			});
	}

	@ParameterizedTest(name = "원뱅킹 HTTP 상태={0}")
	@ValueSource(ints = {201, 302, 429, 500, 502, 503})
	@DisplayName("예상하지 않은 상태나 서버 장애를 회원 불일치로 처리하지 않는다")
	void mapsUnavailableResponse(int remoteStatus) {
		stub(remoteStatus, "");

		assertUnavailable();
	}

	@ParameterizedTest(name = "원뱅킹 HTTP 상태={0}")
	@ValueSource(ints = {400, 403, 404, 409})
	@DisplayName("알 수 없는 오류 코드를 임의의 업무 거절로 해석하지 않는다")
	void doesNotGuessUnknownErrorCode(int remoteStatus) {
		stub(remoteStatus, "{\"code\":\"UNKNOWN_ERROR\",\"message\":\"test\"}");

		assertUnavailable();
	}

	@Test
	@DisplayName("HTML 404 응답을 고객 불일치로 처리하지 않는다")
	void rejectsNonJsonErrorResponse() {
		stub(404, "<html>Not Found</html>");

		assertThatThrownBy(() -> client.link(request())).isInstanceOfSatisfying(WonbankCommunicationException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@ParameterizedTest(name = "통신 오류={0}")
	@ValueSource(strings = {"TIMEOUT", "TRANSPORT_ERROR"})
	@DisplayName("통신 오류는 그대로 전달하고 자동 재호출하지 않는다")
	void propagatesCommunicationFailure(String reason) {
		WonbankCommunicationException failure = new WonbankCommunicationException(Reason.valueOf(reason));

		when(http.post(eq(PATH), anyString())).thenThrow(failure);

		assertThatThrownBy(() -> client.link(request())).isSameAs(failure);

		verify(http).post(eq(PATH), anyString());
		verifyNoMoreInteractions(http);
	}

	@Test
	@DisplayName("DTO 문자열 표현에 회원 정보와 원뱅킹 참조값을 노출하지 않는다")
	void redactsDtoValues() {
		WonbankMemberLinkRequest request = request();

		WonbankMemberLinkResponse response = new WonbankMemberLinkResponse(7L, CUSTOMER_REF, "INSURANCE", "123");

		assertThat(request.toString()).doesNotContain("테스트 회원", "01000000000", "0000000000000");

		assertThat(response.toString()).doesNotContain(CUSTOMER_REF, "123");
	}

	private void assertUnavailable() {
		assertThatThrownBy(() -> client.link(request())).isInstanceOfSatisfying(WonbankMemberLinkException.class,
			exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(503);

				assertThat(exception.getCode()).isEqualTo("WONBANK_MEMBER_LINK_UNAVAILABLE");
			});
	}

	private void stub(int statusCode, String body) {
		when(http.post(eq(PATH), anyString())).thenReturn(new WonbankHttpResponse(statusCode, body));
	}

	private WonbankMemberLinkRequest request() {
		// 형식 검증용 합성 값이며 실제 식별번호가 아니다.
		return new WonbankMemberLinkRequest("123", "테스트 회원", NationalityType.DOMESTIC, "01000000000", "0000000000000");
	}
}