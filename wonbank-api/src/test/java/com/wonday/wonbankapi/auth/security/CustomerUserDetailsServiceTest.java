package com.wonday.wonbankapi.auth.security;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("고객 인증 정보 조회 단위 테스트")
class CustomerUserDetailsServiceTest {

	@Mock
	private BankCustomerRepository customers;

	@ParameterizedTest
	@EnumSource(CustomerStatus.class)
	@DisplayName("고객 상태를 인증 활성 여부에 반영하고 고객 ID와 권한을 전달한다")
	void mapsCustomerStatusAndCredentials(CustomerStatus status) {
		BankCustomer customer = TestFixtures.customer(1L, status, CustomerType.INDIVIDUAL);
		when(customers.findByLoginId("user1")).thenReturn(Optional.of(customer));
		CustomerPrincipal principal = (CustomerPrincipal)new CustomerUserDetailsService(customers)
			.loadUserByUsername("user1");
		assertThat(principal.getCustomerId()).isEqualTo(1L);
		assertThat(principal.getPassword()).isEqualTo(customer.passwordHash());
		assertThat(principal.isEnabled()).isEqualTo(status == CustomerStatus.ACTIVE);
		assertThat(principal.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("ROLE_CUSTOMER");
		principal.eraseCredentials();
		assertThat(principal.getPassword()).isNull();
	}

	@Test
	@DisplayName("존재하지 않는 로그인 ID는 인증 정보 없음 예외를 발생시킨다")
	void rejectsUnknownLoginId() {
		when(customers.findByLoginId("missing")).thenReturn(Optional.empty());
		assertThatThrownBy(() -> new CustomerUserDetailsService(customers).loadUserByUsername("missing"))
			.isInstanceOf(UsernameNotFoundException.class);
	}
}
