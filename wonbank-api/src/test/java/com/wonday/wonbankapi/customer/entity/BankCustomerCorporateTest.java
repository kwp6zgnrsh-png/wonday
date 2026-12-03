package com.wonday.wonbankapi.customer.entity;

import static org.assertj.core.api.Assertions.*;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("법인 고객 생성")
class BankCustomerCorporateTest {

	private static final String LOGIN_ID = "insurer01";
	private static final String PASSWORD_HASH = "test-only-password-hash";
	private static final String NAME = "테스트 보험사";
	private static final String PHONE = "0212345678";

	@Test
	@DisplayName("법인 고객은 활성 상태로 생성하고 개인 식별번호 유형을 지정하지 않는다")
	void createsCorporateCustomer() {
		BankCustomer customer = BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, "  " + NAME + "  ", PHONE,
			TestFixtures.nowUtc().plusNanos(789));

		assertThat(customer.getId()).isNull();
		assertThat(customer.getLoginId()).isEqualTo(LOGIN_ID);
		assertThat(customer.passwordHash()).isEqualTo(PASSWORD_HASH);
		assertThat(customer.getName()).isEqualTo(NAME);
		assertThat(customer.getPhone()).isEqualTo(PHONE);
		assertThat(customer.getCustomerType()).isEqualTo(CustomerType.CORPORATE);
		assertThat(customer.getStatus()).isEqualTo(CustomerStatus.ACTIVE);

		assertThat(customer.getNationalityType()).isNull();
		assertThat(customer.getIdentityType()).isNull();
		assertThat(customer.hasRegisteredIdentity()).isFalse();

		assertThat(UUID.fromString(customer.getCustomerRef()).toString()).isEqualTo(customer.getCustomerRef());

		assertThat(ReflectionTestUtils.getField(customer, "createdAt")).isEqualTo(TestFixtures.nowUtc());
		assertThat(ReflectionTestUtils.getField(customer, "updatedAt")).isEqualTo(TestFixtures.nowUtc());
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"abc", "abcdefghijklm", "보험사계정", "insurer 01"})
	@DisplayName("누락되거나 형식에 맞지 않는 로그인 ID는 거부한다")
	void rejectsInvalidLoginId(String loginId) {
		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(loginId, PASSWORD_HASH, NAME, PHONE,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"bank", "insurer_0001"})
	@DisplayName("로그인 ID의 4자와 12자 경계값을 허용한다")
	void acceptsLoginIdBoundaries(String loginId) {
		BankCustomer customer = BankCustomer.createCorporateCustomer(loginId, PASSWORD_HASH, NAME, PHONE,
			TestFixtures.nowUtc());

		assertThat(customer.getLoginId()).isEqualTo(loginId);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\n"})
	@DisplayName("비밀번호 해시가 없거나 공백이면 거부한다")
	void rejectsMissingPasswordHash(String passwordHash) {
		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(LOGIN_ID, passwordHash, NAME, PHONE,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("비밀번호 해시의 저장 길이를 초과하면 거부한다")
	void rejectsExcessivePasswordHashLength() {
		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(LOGIN_ID, "h".repeat(256), NAME, PHONE,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\n"})
	@DisplayName("법인 이름이 없거나 공백이면 거부한다")
	void rejectsMissingName(String name) {
		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, name, PHONE,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("법인 이름 100자를 허용하고 101자는 거부한다")
	void validatesNameLength() {
		BankCustomer accepted = BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, "가".repeat(100), PHONE,
			TestFixtures.nowUtc());

		assertThat(accepted.getName()).hasSize(100);

		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, "가".repeat(101), PHONE,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "02-1234-5678", "123456789", "012345678901", "abcdefghij"})
	@DisplayName("전화번호 누락과 숫자 10~11자리 이외의 형식은 거부한다")
	void rejectsInvalidPhone(String phone) {
		assertThatThrownBy(() -> BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, NAME, phone,
			TestFixtures.nowUtc())).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0212345678", "01012345678"})
	@DisplayName("전화번호는 숫자 10자리와 11자리를 허용한다")
	void acceptsValidPhone(String phone) {
		BankCustomer customer = BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, NAME, phone,
			TestFixtures.nowUtc());

		assertThat(customer.getPhone()).isEqualTo(phone);
	}

	@Test
	@DisplayName("생성 시각이 없으면 거부한다")
	void rejectsMissingCreationTime() {
		assertThatThrownBy(
			() -> BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, NAME, PHONE, null)).isInstanceOf(
			NullPointerException.class);
	}
}