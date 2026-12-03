package com.wonday.wonbankapi.auth.security;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("로그인 고객 권한 매핑")
class CustomerPrincipalRoleTest {

	private static final Long CUSTOMER_ID = 1L;

	@ParameterizedTest
	@EnumSource(CustomerType.class)
	@DisplayName("고객 유형만으로 관리자 권한을 부여하지 않는다")
	void doesNotGrantAdminByCustomerType(CustomerType customerType) {
		BankCustomer customer = TestFixtures.customer(CUSTOMER_ID, CustomerStatus.ACTIVE, customerType);

		CustomerPrincipal principal = new CustomerPrincipal(customer);

		assertThat(customer.getCustomerRole()).isEqualTo(CustomerRole.CUSTOMER);

		assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority)
			.containsExactly("ROLE_CUSTOMER");

		assertThat(principal.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(principal.getUsername()).isEqualTo(customer.getLoginId());
	}

	@Test
	@DisplayName("법인 생성 메서드도 일반 사용자 권한으로 생성한다")
	void corporateFactoryDoesNotGrantAdmin() {
		BankCustomer customer = BankCustomer.createCorporateCustomer("insurer01", "test-only-password-hash", "테스트 보험사",
			"0212345678", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);

		CustomerPrincipal principal = new CustomerPrincipal(customer);

		assertThat(customer.getCustomerType()).isEqualTo(CustomerType.CORPORATE);
		assertThat(customer.getCustomerRole()).isEqualTo(CustomerRole.CUSTOMER);

		assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority)
			.containsExactly("ROLE_CUSTOMER");
	}

	@Test
	@DisplayName("명시적으로 지정된 관리자는 일반 사용자와 관리자 권한을 함께 가진다")
	void grantsAdminAndCustomerAuthorities() {
		BankCustomer customer = admin(CustomerStatus.ACTIVE);

		CustomerPrincipal principal = new CustomerPrincipal(customer);

		assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority)
			.containsExactlyInAnyOrder("ROLE_CUSTOMER", "ROLE_ADMIN");

		assertThat(principal.isEnabled()).isTrue();
		assertThat(principal.getCustomerId()).isEqualTo(CUSTOMER_ID);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("관리자 권한이 있어도 정지·해지 고객은 비활성 사용자로 매핑한다")
	void disablesUnavailableAdmin(CustomerStatus status) {
		CustomerPrincipal principal = new CustomerPrincipal(admin(status));

		assertThat(principal.isEnabled()).isFalse();
	}

	@Test
	@DisplayName("인증 후 비밀번호를 지워도 고객 식별값과 관리자 권한은 유지한다")
	void preservesAuthoritiesAfterErasingCredentials() {
		CustomerPrincipal principal = new CustomerPrincipal(admin(CustomerStatus.ACTIVE));

		principal.eraseCredentials();

		assertThat(principal.getPassword()).isNull();
		assertThat(principal.getCustomerId()).isEqualTo(CUSTOMER_ID);

		assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority)
			.containsExactlyInAnyOrder("ROLE_CUSTOMER", "ROLE_ADMIN");
	}

	private BankCustomer admin(CustomerStatus status) {
		BankCustomer customer = TestFixtures.customer(CUSTOMER_ID, status, CustomerType.INDIVIDUAL);

		// DB에 ADMIN 권한이 지정된 고객을 재현한다.
		ReflectionTestUtils.setField(customer, "customerRole", CustomerRole.ADMIN);

		return customer;
	}
}