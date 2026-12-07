package com.wonday.farm.banking.onewon.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.testsupport.IdentityTestKeys;

@DisplayName("1원 인증 요청 지문의 v1 호환성과 키 검증 단위 테스트")
class WonbankOneWonRequestFingerprintTest {

	// 별도의 Python hmac/sha256으로 계산한 길이 접두사 v1 고정 벡터. 테스트 실행 중 구현으로 만들지 않는다.
	private static final String V1 = "f2fa977b80076d4b977550f6c203a9a4ce8dfd6694c524dda14ec5c48fc4bbab";
	private final WonbankOneWonRequestFingerprint fingerprints = configured(IdentityTestKeys.HMAC_KEY, false);

	@Test
	@DisplayName("합성 키와 요청은 저장된 v1 고정 지문과 일치하고 하이픈 표기는 같게 처리한다")
	void preservesV1Fingerprint() {
		assertThat(fingerprints.fingerprint(request())).isEqualTo(V1);
		WonbankOneWonStartRequest formatted = new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC,
			"01012345678", IdentityTestKeys.NUMBER_WITH_HYPHEN, "020", "1002-123-456789");
		assertThat(fingerprints.fingerprint(formatted)).isEqualTo(V1);
		assertThat(fingerprints.matches(V1, formatted)).isTrue();
	}

	@ParameterizedTest
	@MethodSource("changedRequests")
	@DisplayName("회원·이름·국적·전화·식별번호·은행·계좌 중 하나라도 바뀌면 기존 요청으로 인정하지 않는다")
	void rejectsChangedInput(WonbankOneWonStartRequest changed) {
		assertThat(fingerprints.fingerprint(changed)).isNotEqualTo(V1);
		assertThat(fingerprints.matches(V1, changed)).isFalse();
	}

	static Stream<WonbankOneWonStartRequest> changedRequests() {
		return Stream.of(
			new WonbankOneWonStartRequest("6", "인증 회원", NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.NUMBER, "020", "1002123456789"),
			new WonbankOneWonStartRequest("5", "변경 회원", NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.NUMBER, "020", "1002123456789"),
			new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.FOREIGN, "01012345678", IdentityTestKeys.NUMBER, "020", "1002123456789"),
			new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345679", IdentityTestKeys.NUMBER, "020", "1002123456789"),
			new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.OTHER_NUMBER, "020", "1002123456789"),
			new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.NUMBER, "021", "1002123456789"),
			new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.NUMBER, "020", "1002123456788"));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "bad", "F2FA977B80076D4B977550F6C203A9A4CE8DFD6694C524DDA14EC5C48FC4BBAB"})
	@DisplayName("저장 지문의 누락과 형식 오류는 일치로 처리하지 않는다")
	void rejectsInvalidStoredFingerprint(String expected) {
		assertThat(fingerprints.matches(expected, request())).isFalse();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "%%%", "YQ=="})
	@DisplayName("잘못된 키는 활성 연동 시작을 막고 비활성 상태에서도 지문을 만들지 않는다")
	void rejectsUnusableKeys(String key) {
		assertThatThrownBy(() -> configured(key, true)).isInstanceOf(IllegalArgumentException.class);
		WonbankOneWonRequestFingerprint disabled = configured(key, false);
		assertThatThrownBy(() -> disabled.fingerprint(request())).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("32바이트 이외 길이와 다른 키는 기존 지문을 재현하지 못한다")
	void checksKeyLengthAndValue() {
		for (int length : new int[] {31, 33}) {
			assertThatThrownBy(() -> configured(IdentityTestKeys.key(length, (byte)0x22), true))
				.isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(configured(IdentityTestKeys.OTHER_KEY, true).matches(V1, request())).isFalse();
		assertThatThrownBy(() -> fingerprints.fingerprint(null)).isInstanceOf(NullPointerException.class);
	}

	private static WonbankOneWonRequestFingerprint configured(String key, boolean enabled) {
		return new WonbankOneWonRequestFingerprint(new WonbankProperties(enabled, null,
			"synthetic-token", null, null), key);
	}

	private static WonbankOneWonStartRequest request() {
		return new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678",
			IdentityTestKeys.NUMBER, "020", "1002123456789");
	}
}
