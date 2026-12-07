package com.wonday.farm.banking.accountlink.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.testsupport.WonbankHttpFixture;

import tools.jackson.databind.ObjectMapper;

@Tag("integration")
@DisplayName("농업 계좌 동의 검증 실제 HTTP 계약 통합 테스트")
class WonbankAccountGrantHttpIntegrationTest {

	private static final String CUSTOMER = "aaaaaaaa-1111-4111-8111-111111111111";
	private static final String ACCOUNT = "bbbbbbbb-2222-4222-8222-222222222222";
	private static final String GRANT = "cccccccc-3333-4333-8333-333333333333";
	private static final String CHECKED = "2026-12-07T12:00:00.123456+09:00";
	private final ObjectMapper mapper = new ObjectMapper();
	private WonbankHttpFixture server;
	private WonbankAccountGrantVerificationClient client;

	@BeforeEach
	void setUp() throws Exception {
		server = new WonbankHttpFixture();
		client = new WonbankAccountGrantVerificationClient(server.client(), mapper);
	}

	@AfterEach
	void closeServer() throws Exception {
		server.close();
	}

	@ParameterizedTest
	@EnumSource(Purpose.class)
	@DisplayName("출금과 수령 목적을 실제 JSON 요청에 넣고 무기한 동의를 검증한다")
	void verifiesBothPurposes(Purpose purpose) throws Exception {
		server.reply(200, success(purpose, "null"));
		WonbankAccountGrantVerificationRequest input = request(purpose);
		WonbankAccountGrantVerificationResponse result = client.verify(input, 7L);
		assertThat(result.linkId()).isEqualTo(7L);
		assertThat(result.externalMemberId()).isEqualTo("5");
		assertThat(result.customerRef()).isEqualTo(CUSTOMER);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);
		assertThat(result.scope()).isEqualTo(purpose);
		assertThat(result.consentVersion()).isEqualTo("v1");
		assertThat(result.expiresAt()).isNull();
		assertThat(result.checkedAt()).isEqualTo(OffsetDateTime.parse(CHECKED));
		WonbankHttpFixture.Request sent = server.takeRequest();
		assertThat(sent.method()).isEqualTo("POST");
		assertThat(sent.path()).isEqualTo("/api/internal/account-grants/verify");
		assertThat(sent.authorization()).isEqualTo("Bearer " + WonbankHttpFixture.TOKEN);
		assertThat(sent.contentType()).isEqualTo("application/json");
		assertThat(sent.accept()).isEqualTo("application/json");
		assertThat(sent.cookie()).isNull();
		assertThat(mapper.readTree(sent.body())).isEqualTo(mapper.valueToTree(input));
	}

	@ParameterizedTest
	@EnumSource(Purpose.class)
	@DisplayName("검증 시점 이후 만료되는 동의는 오프셋과 마이크로초를 유지한다")
	void verifiesExpiringConsent(Purpose purpose) {
		String expiry = "2026-12-08T12:00:00.123456+09:00";
		server.reply(200, success(purpose, "\"" + expiry + "\""));
		assertThat(client.verify(request(purpose), 7L).expiresAt()).isEqualTo(OffsetDateTime.parse(expiry));
	}

	@ParameterizedTest
	@CsvSource({"401,UNKNOWN,WONBANK_AUTHENTICATION_FAILED,503",
		"403,SERVICE_ACCESS_DENIED,WONBANK_AUTHENTICATION_FAILED,503",
		"403,ACCOUNT_GRANT_NOT_AUTHORIZED,WONBANK_ACCOUNT_GRANT_NOT_AUTHORIZED,403",
		"400,INVALID_REQUEST,INVALID_WONBANK_ACCOUNT_INFORMATION,400",
		"400,UNKNOWN,WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE,503",
		"403,UNKNOWN,WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE,503",
		"404,UNKNOWN,WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE,503",
		"500,UNKNOWN,WONBANK_ACCOUNT_VERIFICATION_UNAVAILABLE,503"})
	@DisplayName("은행의 거절을 사용자 동의 오류와 서버 인증 장애로 구분한다")
	void mapsHttpErrors(int status, String code, String expectedCode, int expectedStatus) {
		server.reply(status, "{\"code\":\"" + code + "\",\"message\":\"remote-private-message\"}");
		assertThatThrownBy(() -> client.verify(request(Purpose.SALARY_PAYMENT), 7L))
			.isInstanceOfSatisfying(WonbankAccountLinkException.class, error -> {
				assertThat(error.getCode()).isEqualTo(expectedCode);
				assertThat(error.getStatus().value()).isEqualTo(expectedStatus);
				assertThat(error.getMessage()).doesNotContain("remote-private-message");
			});
		assertThat(server.calls()).isEqualTo(1);
	}

	@ParameterizedTest
	@MethodSource("invalidPayloads")
	@DisplayName("200 응답이라도 다른 회원·동의·목적 또는 저장 불가능한 시각은 거절한다")
	void rejectsInvalidContract(String body) {
		server.reply(200, body);
		assertThatThrownBy(() -> client.verify(request(Purpose.SALARY_PAYMENT), 7L))
			.isInstanceOfSatisfying(WonbankCommunicationException.class,
				error -> assertThat(error.getReason()).isEqualTo(WonbankCommunicationException.Reason.INVALID_RESPONSE));
	}

	static Stream<String> invalidPayloads() {
		String valid = success(Purpose.SALARY_PAYMENT, "null");
		return Stream.of("{}", "[]", "null", "{", valid + "{}",
			valid.replace("\"linkId\":7", "\"linkId\":8"), valid.replace("\"linkId\":7", "\"linkId\":7.0"),
			valid.replace("\"linkId\":7", "\"linkId\":0"),
			valid.replace("\"externalMemberId\":\"5\"", "\"externalMemberId\":\"6\""),
			valid.replace(ACCOUNT, CUSTOMER), valid.replace(GRANT, CUSTOMER), valid.replace(CUSTOMER, "invalid"),
			valid.replace("SALARY_PAYMENT", "SALARY_RECEIVE"), valid.replace("SALARY_PAYMENT", "UNKNOWN"),
			valid.replace("\"consentVersion\":\"v1\"", "\"consentVersion\":\"v2\""),
			valid.replace("\"expiresAt\":null,", ""), valid.replace("\"expiresAt\":null", "\"expiresAt\":false"),
			valid.replace("\"expiresAt\":null", "\"expiresAt\":\"" + CHECKED + "\""),
			valid.replace(CHECKED, "invalid"), valid.replace(CHECKED, "2026-12-07T12:00:00.123456789+09:00"),
			valid.replace(CHECKED, "9999-12-31T23:59:59-01:00"),
			valid.replace("\"linkId\":7", "\"linkId\":7,\"linkId\":7"));
	}

	private static WonbankAccountGrantVerificationRequest request(Purpose purpose) {
		return new WonbankAccountGrantVerificationRequest("5", ACCOUNT, GRANT, purpose);
	}

	private static String success(Purpose purpose, String expiry) {
		return """
			{"linkId":7,"externalMemberId":"5","customerRef":"%s","accountRef":"%s","grantRef":"%s",
			 "scope":"%s","consentVersion":"v1","expiresAt":%s,"checkedAt":"%s"}
			""".formatted(CUSTOMER, ACCOUNT, GRANT, purpose, expiry, CHECKED);
	}
}
