package com.wonday.wonbankapi.account.crypto;

import static org.assertj.core.api.Assertions.*;

import java.util.Base64;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.support.AccountCryptoV1Vectors;

@DisplayName("계좌번호 암호화 및 HMAC 단위 테스트")
class AccountNumberCryptoTest {

	private final AccountNumberCrypto crypto = TestFixtures.crypto();
	private static final String NUMBER = TestFixtures.ACCOUNT_NUMBER;

	@Test
	@DisplayName("계좌 지문은 독립 계산한 기존 v1 HMAC 고정값과 일치한다")
	void accountFingerprintMatchesPersistedV1Vector() {
		AccountNumberCrypto v1Crypto = new AccountNumberCrypto(
			AccountCryptoV1Vectors.ENCRYPTION_KEY, AccountCryptoV1Vectors.HMAC_KEY);
		assertThat(v1Crypto.fingerprint(AccountCryptoV1Vectors.BANK_CODE, AccountCryptoV1Vectors.ACCOUNT_NUMBER))
			.isEqualTo(AccountCryptoV1Vectors.ACCOUNT_HMAC);
	}

	@Test
	@DisplayName("HMAC 키 검증값은 독립 계산한 기존 v1 고정값과 일치한다")
	void keyVerificationMatchesPersistedV1Vector() {
		AccountNumberCrypto v1Crypto = new AccountNumberCrypto(
			AccountCryptoV1Vectors.ENCRYPTION_KEY, AccountCryptoV1Vectors.HMAC_KEY);
		assertThat(v1Crypto.hmacKeyVerificationValue()).isEqualTo(AccountCryptoV1Vectors.KEY_VERIFICATION);
	}

	@Test
	@DisplayName("같은 번호를 다른 암호문으로 암호화하고 각각 원문으로 복호화한다")
	void encryptsWithFreshIvAndRoundTrips() {
		String first = crypto.encrypt("020", NUMBER);
		String second = crypto.encrypt("020", NUMBER);
		assertThat(first).startsWith("v1:").isNotEqualTo(second).doesNotContain(NUMBER);
		assertThat(crypto.decrypt("020", first)).isEqualTo(NUMBER);
		assertThat(crypto.decrypt("020", second)).isEqualTo(NUMBER);
	}

	@Test
	@DisplayName("인증 태그가 변조된 암호문은 복호화하지 않는다")
	void rejectsTamperedCiphertext() {
		byte[] payload = Base64.getDecoder().decode(crypto.encrypt("020", NUMBER).substring(3));
		payload[payload.length - 1] ^= 1;
		String tampered = "v1:" + Base64.getEncoder().encodeToString(payload);
		assertThatThrownBy(() -> crypto.decrypt("020", tampered)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("다른 암호화 키나 은행 코드로는 암호문을 복호화하지 않는다")
	void bindsCiphertextToKeyAndBankCode() {
		String ciphertext = crypto.encrypt("020", NUMBER);
		AccountNumberCrypto otherKey = new AccountNumberCrypto(TestFixtures.key(3), TestFixtures.key(2));
		assertThatThrownBy(() -> otherKey.decrypt("020", ciphertext)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> crypto.decrypt("088", ciphertext)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("HMAC은 같은 입력에 일정하고 키 은행 코드 계좌번호가 달라지면 달라진다")
	void fingerprintsIncludeKeyBankAndNumber() {
		String fingerprint = crypto.fingerprint("020", NUMBER);
		assertThat(fingerprint).matches("[0-9a-f]{64}").isEqualTo(crypto.fingerprint("020", NUMBER));
		assertThat(fingerprint).isNotEqualTo(crypto.fingerprint("088", NUMBER));
		assertThat(fingerprint).isNotEqualTo(crypto.fingerprint("020", "1002987654321"));
		AccountNumberCrypto otherKey = new AccountNumberCrypto(TestFixtures.key(1), TestFixtures.key(3));
		assertThat(fingerprint).isNotEqualTo(otherKey.fingerprint("020", NUMBER));
	}

	@Test
	@DisplayName("암호화 키 변경은 HMAC 키 검증값에 영향을 주지 않지만 HMAC 키 변경은 반영한다")
	void verificationValueDependsOnlyOnHmacKey() {
		assertThat(crypto.hmacKeyVerificationValue()).matches("[0-9a-f]{64}")
			.isEqualTo(new AccountNumberCrypto(TestFixtures.key(3), TestFixtures.key(2)).hmacKeyVerificationValue())
			.isNotEqualTo(new AccountNumberCrypto(TestFixtures.key(1), TestFixtures.key(3)).hmacKeyVerificationValue());
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"not-base64!", "YWJj"})
	@DisplayName("누락되거나 Base64 형식 또는 길이가 잘못된 키는 거부한다")
	void rejectsInvalidKeys(String key) {
		assertThatThrownBy(() -> new AccountNumberCrypto(key, TestFixtures.key(2)))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new AccountNumberCrypto(TestFixtures.key(1), key))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("암호화 키와 HMAC 키가 같으면 거부한다")
	void rejectsReusedKey() {
		assertThatThrownBy(() -> new AccountNumberCrypto(TestFixtures.key(1), TestFixtures.key(1)))
			.isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"1002-123-456789", "10021234567890", "9999123456789", "1002abcdefghi"})
	@DisplayName("지원하지 않는 계좌번호 형식은 암호화와 HMAC 계산에서 거부한다")
	void rejectsInvalidAccountNumbers(String number) {
		assertThatThrownBy(() -> crypto.encrypt("020", number)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> crypto.fingerprint("020", number)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"20", "0020", "ABC"})
	@DisplayName("숫자 3자리가 아닌 은행 코드는 거부한다")
	void rejectsInvalidBankCodes(String bankCode) {
		assertThatThrownBy(() -> crypto.encrypt(bankCode, NUMBER)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> crypto.fingerprint(bankCode, NUMBER)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> crypto.decrypt(bankCode, "v1:invalid")).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"v2:AAAA", "v1:!", "v1:YWJj"})
	@DisplayName("암호문의 버전 Base64 형식 또는 길이가 잘못되면 거부한다")
	void rejectsMalformedCiphertext(String ciphertext) {
		assertThatThrownBy(() -> crypto.decrypt("020", ciphertext)).isInstanceOf(IllegalStateException.class);
	}
}
