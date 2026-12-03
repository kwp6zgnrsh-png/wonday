package com.wonday.wonbankapi.customer.crypto;

import static org.assertj.core.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("고객 식별번호 암호화 및 v1 HMAC 호환성 단위 테스트")
class CustomerIdentityCryptoTest {

	private static final String CUSTOMER_REF = "00000000-0000-0000-0000-000000000001";
	private final CustomerIdentityCrypto crypto = TestFixtures.identityCrypto();

	@ParameterizedTest
	@EnumSource(IdentityType.class)
	@DisplayName("식별번호를 매번 다른 암호문으로 저장하고 고객과 식별번호 종류에 결합한다")
	void encryptsAndBindsToCustomerAndType(IdentityType type) throws Exception {
		String first = crypto.encrypt(CUSTOMER_REF, type, "000000-0000000");
		String second = crypto.encrypt(CUSTOMER_REF, type, TestFixtures.IDENTITY_NUMBER);
		assertThat(first).startsWith("v1:").isNotEqualTo(second).doesNotContain(TestFixtures.IDENTITY_NUMBER);
		assertThat(decryptV1(first, CUSTOMER_REF, type)).isEqualTo(TestFixtures.IDENTITY_NUMBER);
		assertThat(decryptV1(second, CUSTOMER_REF, type)).isEqualTo(TestFixtures.IDENTITY_NUMBER);
		assertThatThrownBy(() -> decryptV1(first, "00000000-0000-0000-0000-000000000002", type))
			.isInstanceOf(GeneralSecurityException.class);
		IdentityType otherType = type == IdentityType.RESIDENT_REGISTRATION_NUMBER
			? IdentityType.FOREIGN_REGISTRATION_NUMBER : IdentityType.RESIDENT_REGISTRATION_NUMBER;
		assertThatThrownBy(() -> decryptV1(first, CUSTOMER_REF, otherType))
			.isInstanceOf(GeneralSecurityException.class);
	}

	@Test
	@DisplayName("주민번호와 외국인번호 지문은 독립 계산한 v1 고정값과 일치한다")
	void matchesFixedV1FingerprintVectors() {
		assertThat(crypto.fingerprint(IdentityType.RESIDENT_REGISTRATION_NUMBER, TestFixtures.IDENTITY_NUMBER))
			.isEqualTo(TestFixtures.IDENTITY_HMAC_V1);
		assertThat(crypto.fingerprint(IdentityType.FOREIGN_REGISTRATION_NUMBER, TestFixtures.IDENTITY_NUMBER))
			.isEqualTo(TestFixtures.FOREIGN_IDENTITY_HMAC_V1);
	}

	@Test
	@DisplayName("키 검증값은 독립 계산한 v1 고정값과 일치하며 HMAC 키가 달라지면 달라진다")
	void matchesFixedV1KeyVerificationVector() {
		assertThat(crypto.hmacKeyVerificationValue()).isEqualTo(TestFixtures.IDENTITY_KEY_VERIFICATION_V1);
		assertThat(new CustomerIdentityCrypto(TestFixtures.key(23), TestFixtures.key(22)).hmacKeyVerificationValue())
			.isEqualTo(TestFixtures.IDENTITY_KEY_VERIFICATION_V1);
		assertThat(new CustomerIdentityCrypto(TestFixtures.key(21), TestFixtures.key(23)).hmacKeyVerificationValue())
			.isNotEqualTo(TestFixtures.IDENTITY_KEY_VERIFICATION_V1);
	}

	@Test
	@DisplayName("하이픈 유무는 HMAC에 영향을 주지 않지만 번호와 키의 변경은 반영한다")
	void fingerprintsNormalizedNumberWithSeparateKey() {
		String fingerprint = crypto.fingerprint(IdentityType.RESIDENT_REGISTRATION_NUMBER, "000000-0000000");
		assertThat(fingerprint).isEqualTo(TestFixtures.IDENTITY_HMAC_V1)
			.isNotEqualTo(crypto.fingerprint(IdentityType.RESIDENT_REGISTRATION_NUMBER, "0000000000001"));
		CustomerIdentityCrypto otherKey = new CustomerIdentityCrypto(TestFixtures.key(21), TestFixtures.key(23));
		assertThat(fingerprint).isNotEqualTo(otherKey.fingerprint(IdentityType.RESIDENT_REGISTRATION_NUMBER,
			TestFixtures.IDENTITY_NUMBER));
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"!invalid", "YWJj"})
	@DisplayName("누락되거나 형식과 길이가 잘못된 식별번호 암호화 키 및 HMAC 키는 거부한다")
	void rejectsInvalidKeys(String key) {
		assertThatThrownBy(() -> new CustomerIdentityCrypto(key, TestFixtures.key(22)))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> new CustomerIdentityCrypto(TestFixtures.key(21), key))
			.isInstanceOf(IllegalStateException.class);
	}

	@Test
	@DisplayName("식별번호 암호화 키와 HMAC 키를 같은 값으로 사용할 수 없다")
	void rejectsReusedKey() {
		assertThatThrownBy(() -> new CustomerIdentityCrypto(TestFixtures.key(21), TestFixtures.key(21)))
			.isInstanceOf(IllegalStateException.class);
	}

	// 운영 코드의 복호화 메서드가 아닌 JCE로 v1 암호문 형식과 AAD 계약을 검증한다.
	private static String decryptV1(String ciphertext, String customerRef, IdentityType type) throws Exception {
		byte[] payload = Base64.getDecoder().decode(ciphertext.substring(3));
		assertThat(payload).hasSize(41);
		Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
		cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(TestFixtures.key(21)), "AES"),
			new GCMParameterSpec(128, Arrays.copyOfRange(payload, 0, 12)));
		cipher.updateAAD(("wonbank-customer-identity:v1:" + customerRef + ":" + type.name())
			.getBytes(StandardCharsets.UTF_8));
		return new String(cipher.doFinal(Arrays.copyOfRange(payload, 12, payload.length)), StandardCharsets.UTF_8);
	}
}
