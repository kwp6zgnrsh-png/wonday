package com.wonday.wonbankapi.accountverification.service;

import static org.assertj.core.api.Assertions.*;

import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

@DisplayName("계좌 확인 요청 지문 계산")
class AccountVerificationFingerprintTest {

	private static final String GRANT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String ACCOUNT_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String OTHER_REF = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";

	// Python hashlib.sha256으로 독립 계산한 v1 기댓값.
	// 각 UTF-8 필드 앞에 struct.pack(">I", 바이트 길이)를 붙여 계산했다.
	private static final String EXPECTED_V1 = "8e1bc10ce18426cdaaf5676920ef922183c0f6ede025f3d76851284b849b3069";

	private final AccountVerificationFingerprint calculator = new AccountVerificationFingerprint();

	@Test
	@DisplayName("v1 요청 지문이 독립 계산한 고정 기댓값과 일치한다")
	void matchesFixedV1Fingerprint() {
		String fingerprint = calculator.calculate(ClientService.FARM, request());

		assertThat(fingerprint).isEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("같은 요청은 반복 계산해도 같은 지문을 반환한다")
	void producesSameFingerprintForSameRequest() {
		String first = calculator.calculate(ClientService.FARM, request());
		String second = calculator.calculate(ClientService.FARM, request());

		assertThat(second).isEqualTo(first);
	}

	@Test
	@DisplayName("같은 내용이라도 호출 서비스가 다르면 지문이 다르다")
	void distinguishesClientService() {
		String farm = calculator.calculate(ClientService.FARM, request());
		String insurance = calculator.calculate(ClientService.INSURANCE, request());

		assertThat(insurance).isNotEqualTo(farm);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("changedRequests")
	@DisplayName("외부 회원·동의·계좌 중 하나가 달라지면 지문이 달라진다")
	void distinguishesChangedRequest(String description, AccountVerificationRequest changed) {
		String originalFingerprint = calculator.calculate(ClientService.FARM, request());
		String changedFingerprint = calculator.calculate(ClientService.FARM, changed);

		assertThat(changedFingerprint).isNotEqualTo(originalFingerprint);
	}

	static Stream<Arguments> changedRequests() {
		return Stream.of(Arguments.of("외부 회원 ID 변경", new AccountVerificationRequest("43", GRANT_REF, ACCOUNT_REF)),
			Arguments.of("동의 참조값 변경", new AccountVerificationRequest("42", OTHER_REF, ACCOUNT_REF)),
			Arguments.of("계좌 참조값 변경", new AccountVerificationRequest("42", GRANT_REF, OTHER_REF)),
			Arguments.of("동의와 계좌 참조값 교환", new AccountVerificationRequest("42", ACCOUNT_REF, GRANT_REF)));
	}

	@Test
	@DisplayName("UUID 참조값의 대소문자가 달라도 같은 지문을 반환한다")
	void normalizesUuidCase() {
		AccountVerificationRequest uppercase = new AccountVerificationRequest("42", GRANT_REF.toUpperCase(Locale.ROOT),
			ACCOUNT_REF.toUpperCase(Locale.ROOT));

		String fingerprint = calculator.calculate(ClientService.FARM, uppercase);

		assertThat(fingerprint).isEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("외부 회원 ID는 대소문자를 구분한다")
	void preservesExternalMemberIdCase() {
		AccountVerificationRequest lowercase = new AccountVerificationRequest("memberA", GRANT_REF, ACCOUNT_REF);
		AccountVerificationRequest uppercase = new AccountVerificationRequest("MemberA", GRANT_REF, ACCOUNT_REF);

		assertThat(calculator.calculate(ClientService.FARM, lowercase)).isNotEqualTo(
			calculator.calculate(ClientService.FARM, uppercase));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "member 42", "회원42"})
	@DisplayName("유효하지 않은 외부 회원 ID는 계산 전에 거부한다")
	void rejectsInvalidExternalMemberId(String externalMemberId) {
		AccountVerificationRequest invalid = new AccountVerificationRequest(externalMemberId, GRANT_REF, ACCOUNT_REF);

		assertThatThrownBy(() -> calculator.calculate(ClientService.FARM, invalid)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"invalid", "1-1-1-1-1", " aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa "})
	@DisplayName("유효하지 않은 동의·계좌 UUID는 계산 전에 거부한다")
	void rejectsInvalidReferences(String reference) {
		AccountVerificationRequest invalidGrant = new AccountVerificationRequest("42", reference, ACCOUNT_REF);
		AccountVerificationRequest invalidAccount = new AccountVerificationRequest("42", GRANT_REF, reference);

		assertThatThrownBy(() -> calculator.calculate(ClientService.FARM, invalidGrant)).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(() -> calculator.calculate(ClientService.FARM, invalidAccount)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("호출 서비스와 요청 객체는 필수다")
	void requiresServiceAndRequest() {
		assertThatThrownBy(() -> calculator.calculate(null, request())).isInstanceOf(NullPointerException.class);

		assertThatThrownBy(() -> calculator.calculate(ClientService.FARM, null)).isInstanceOf(
			NullPointerException.class);
	}

	private AccountVerificationRequest request() {
		return new AccountVerificationRequest("42", GRANT_REF, ACCOUNT_REF);
	}
}