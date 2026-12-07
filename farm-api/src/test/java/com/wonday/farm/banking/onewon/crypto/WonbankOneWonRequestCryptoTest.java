package com.wonday.farm.banking.onewon.crypto;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.identity.NationalityType;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 인증 요청 스냅샷 암호화 단위 테스트")
class WonbankOneWonRequestCryptoTest {

	private static final String REQUEST_REF = "11111111-1111-4111-8111-111111111111";

	private static final String OTHER_REQUEST_REF = "22222222-2222-4222-8222-222222222222";

	@Test
	@DisplayName("암호화한 최초 인증 요청을 원래 내용 그대로 복원한다")
	void restoresOriginalRequest() {
		WonbankOneWonRequestCrypto crypto = crypto(7);
		WonbankOneWonStartRequest request = request();

		String ciphertext = crypto.encrypt(42L, REQUEST_REF, request);

		WonbankOneWonStartRequest restored = crypto.decrypt(42L, REQUEST_REF, ciphertext);

		assertThat(ciphertext).startsWith("v1:");
		assertThat(restored).isEqualTo(request);

		assertThat(request.toString()).doesNotContain(request.identityNumber()).doesNotContain(request.accountNumber());
	}

	@Test
	@DisplayName("다른 회원 ID에서는 요청 스냅샷을 복호화할 수 없다")
	void rejectsDifferentMember() {
		WonbankOneWonRequestCrypto crypto = crypto(7);

		String ciphertext = crypto.encrypt(42L, REQUEST_REF, request());

		assertThatThrownBy(() -> crypto.decrypt(43L, REQUEST_REF, ciphertext)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("다른 인증 요청으로 암호문을 복사해도 복호화되지 않는다")
	void rejectsDifferentRequestRef() {
		WonbankOneWonRequestCrypto crypto = crypto(7);

		String ciphertext = crypto.encrypt(42L, REQUEST_REF, request());

		assertThatThrownBy(() -> crypto.decrypt(42L, OTHER_REQUEST_REF, ciphertext)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("암호문이 변조되면 인증 요청을 복원하지 않는다")
	void rejectsTamperedCiphertext() {
		WonbankOneWonRequestCrypto crypto = crypto(7);

		String ciphertext = crypto.encrypt(42L, REQUEST_REF, request());

		byte[] packed = Base64.getUrlDecoder().decode(ciphertext.substring(3));

		// 인코딩 표기만 바꾸지 않고 실제 암호문 바이트를 변조한다.
		packed[packed.length - 1] ^= 1;

		String tampered = "v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(packed);

		assertThatThrownBy(() -> crypto.decrypt(42L, REQUEST_REF, tampered)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("다른 암호화 키로는 저장된 요청을 복원하지 못한다")
	void rejectsDifferentKey() {
		String ciphertext = crypto(7).encrypt(42L, REQUEST_REF, request());

		assertThatThrownBy(() -> crypto(8).decrypt(42L, REQUEST_REF, ciphertext)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("요청 회원과 스냅샷 소유 회원이 다르면 암호화하지 않는다")
	void rejectsMismatchedRequestOwner() {
		assertThatThrownBy(() -> crypto(7).encrypt(43L, REQUEST_REF, request())).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("연동 활성 상태에서 암호화 키가 없으면 설정 오류로 거절한다")
	void requiresKeyWhenEnabled() {
		assertThatThrownBy(() -> new WonbankOneWonRequestCrypto(properties(), "", new ObjectMapper())).isInstanceOf(
			IllegalArgumentException.class);
	}

	private WonbankOneWonRequestCrypto crypto(int value) {
		byte[] key = new byte[32];
		Arrays.fill(key, (byte)value);

		return new WonbankOneWonRequestCrypto(properties(), Base64.getEncoder().encodeToString(key),
			new ObjectMapper());
	}

	private WonbankProperties properties() {
		return new WonbankProperties(true, URI.create("http://127.0.0.1:8082"), "farm-test-token",
			Duration.ofSeconds(2), Duration.ofSeconds(3));
	}

	private WonbankOneWonStartRequest request() {
		return new WonbankOneWonStartRequest("42", "테스트 회원", NationalityType.DOMESTIC, "01012345678", "0000000000000",
			"020", "1002123456789");
	}
}