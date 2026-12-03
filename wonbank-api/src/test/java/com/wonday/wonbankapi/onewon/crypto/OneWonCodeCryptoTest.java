package com.wonday.wonbankapi.onewon.crypto;

import static org.assertj.core.api.Assertions.*;

import java.util.Base64;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("1원 인증번호 HMAC 계산")
class OneWonCodeCryptoTest {

	private static final String VERIFICATION_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String OTHER_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String CODE = "000123";

	// Python hmac.new(bytes([31]) * 32, message, hashlib.sha256)로 계산.
	// message는 각 UTF-8 필드 앞에 4바이트 big-endian 길이를 붙인 값이다.
	private static final String EXPECTED_V1 = "07196dc620648da9d660fe7da0d445bb6fe4bac9a23c571cb6028f22df9fbbd3";

	private final OneWonCodeCrypto crypto = new OneWonCodeCrypto(TestFixtures.key(31));

	@Test
	@DisplayName("v1 검증값이 독립 계산한 고정 기댓값과 일치한다")
	void matchesFixedV1Value() {
		assertThat(fingerprint()).isEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("같은 키와 입력은 반복 계산해도 같은 검증값을 반환한다")
	void producesSameValueForSameInput() {
		assertThat(fingerprint()).isEqualTo(fingerprint());
	}

	@Test
	@DisplayName("UUID 참조값의 대소문자가 달라도 같은 검증값을 반환한다")
	void normalizesReferenceCase() {
		String result = crypto.fingerprint("AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA", ClientService.FARM, "42", 100L,
			CODE);

		assertThat(result).isEqualTo(EXPECTED_V1);
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("changedInputs")
	@DisplayName("인증 대상이나 인증번호가 달라지면 검증값도 달라진다")
	void distinguishesChangedInput(String description, String verificationRef, ClientService clientService,
		String externalMemberId, Long accountId, String code) {
		String changed = crypto.fingerprint(verificationRef, clientService, externalMemberId, accountId, code);

		assertThat(changed).isNotEqualTo(EXPECTED_V1);
	}

	static Stream<Arguments> changedInputs() {
		return Stream.of(Arguments.of("인증 참조값 변경", OTHER_REF, ClientService.FARM, "42", 100L, CODE),
			Arguments.of("호출 서비스 변경", VERIFICATION_REF, ClientService.INSURANCE, "42", 100L, CODE),
			Arguments.of("외부 회원 변경", VERIFICATION_REF, ClientService.FARM, "43", 100L, CODE),
			Arguments.of("계좌 변경", VERIFICATION_REF, ClientService.FARM, "42", 101L, CODE),
			Arguments.of("인증번호 변경", VERIFICATION_REF, ClientService.FARM, "42", 100L, "000124"));
	}

	@Test
	@DisplayName("HMAC 키가 다르면 같은 입력도 다른 검증값을 반환한다")
	void distinguishesKeys() {
		OneWonCodeCrypto other = new OneWonCodeCrypto(TestFixtures.key(32));

		String result = other.fingerprint(VERIFICATION_REF, ClientService.FARM, "42", 100L, CODE);

		assertThat(result).isNotEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("외부 회원 ID의 대소문자는 구분한다")
	void preservesExternalMemberIdCase() {
		String lowercase = crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, "memberA", 100L, CODE);

		String uppercase = crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, "MemberA", 100L, CODE);

		assertThat(lowercase).isNotEqualTo(uppercase);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"invalid", "1-1-1-1-1"})
	@DisplayName("유효하지 않은 인증 참조값은 거부한다")
	void rejectsInvalidReference(String verificationRef) {
		assertThatThrownBy(
			() -> crypto.fingerprint(verificationRef, ClientService.FARM, "42", 100L, CODE)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("농업·보험 이외의 서비스와 누락된 서비스는 거부한다")
	void rejectsUnsupportedService() {
		assertThatThrownBy(
			() -> crypto.fingerprint(VERIFICATION_REF, ClientService.WONBANK, "42", 100L, CODE)).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(() -> crypto.fingerprint(VERIFICATION_REF, null, "42", 100L, CODE)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "member 42", "회원42"})
	@DisplayName("유효하지 않은 외부 회원 ID는 거부한다")
	void rejectsInvalidExternalMemberId(String externalMemberId) {
		assertThatThrownBy(
			() -> crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, externalMemberId, 100L, CODE)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("계좌 ID는 필수이며 양수여야 한다")
	void rejectsInvalidAccountId(Long accountId) {
		assertThatThrownBy(
			() -> crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, "42", accountId, CODE)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"12345", "1234567", "ABCDEF", "123 45", " 00123"})
	@DisplayName("인증번호는 정확히 숫자 6자리여야 한다")
	void rejectsInvalidCode(String code) {
		assertThatThrownBy(
			() -> crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, "42", 100L, code)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "not-base64!"})
	@DisplayName("누락되거나 Base64 형식이 아닌 키는 거부한다")
	void rejectsInvalidKey(String key) {
		assertThatThrownBy(() -> new OneWonCodeCrypto(key)).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 16, 31, 33, 64})
	@DisplayName("Base64를 해독한 키가 32바이트가 아니면 거부한다")
	void rejectsWrongKeyLength(int byteLength) {
		String key = Base64.getEncoder().encodeToString(new byte[byteLength]);

		assertThatThrownBy(() -> new OneWonCodeCrypto(key)).isInstanceOf(IllegalStateException.class);
	}

	private String fingerprint() {
		return crypto.fingerprint(VERIFICATION_REF, ClientService.FARM, "42", 100L, CODE);
	}
}