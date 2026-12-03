package com.wonday.wonbankapi.admin.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountResponse;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;
import com.wonday.wonbankapi.insurer.service.InsurerVerificationAccountService;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("관리자 보험사 인증 계좌 생성 권한 검증")
class AdminInsurerAccountServiceTest {

	private static final Long ADMIN_ID = 1L;

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private InsurerVerificationAccountService accountService;

	private AdminInsurerAccountService service;

	private final InsurerVerificationAccountRequest request = new InsurerVerificationAccountRequest("insurer01",
		"TestPassword123!", "원데이보험", "0212345678");

	@BeforeEach
	void setUp() {
		service = new AdminInsurerAccountService(customers, accountService);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("활성 관리자임을 확인한 뒤 계좌 생성 결과를 그대로 반환한다")
	void delegatesAfterCheckingCurrentAdmin(boolean accountCreated) {
		BankCustomer administrator = admin(CustomerStatus.ACTIVE);

		InsurerVerificationAccountResponse expected = new InsurerVerificationAccountResponse(
			"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", "020", "6789",
			accountCreated);

		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(administrator));
		when(accountService.create(request)).thenReturn(expected);

		InsurerVerificationAccountResponse result = service.create(ADMIN_ID, request);

		assertThat(result).isSameAs(expected);
		assertThat(result.accountCreated()).isEqualTo(accountCreated);

		InOrder order = inOrder(customers, accountService);

		order.verify(customers).findById(ADMIN_ID);
		order.verify(accountService).create(request);
	}

	@Test
	@DisplayName("관리자 식별값이 없으면 401이며 DB 조회와 생성을 실행하지 않는다")
	void rejectsMissingAdministratorId() {
		assertHttpStatus(null, HttpStatus.UNAUTHORIZED);

		verifyNoInteractions(customers, accountService);
	}

	@Test
	@DisplayName("DB에서 고객이 삭제되었으면 401이며 계좌를 생성하지 않는다")
	void rejectsDeletedAdministrator() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.empty());

		assertHttpStatus(ADMIN_ID, HttpStatus.UNAUTHORIZED);

		verifyNoInteractions(accountService);
	}

	@Test
	@DisplayName("DB의 관리자 권한이 해제되었으면 403이며 계좌를 생성하지 않는다")
	void rejectsRevokedAdminRole() {
		BankCustomer administrator = admin(CustomerStatus.ACTIVE);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);

		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(administrator));

		assertHttpStatus(ADMIN_ID, HttpStatus.FORBIDDEN);

		verifyNoInteractions(accountService);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("관리자 권한이 남아 있어도 정지·해지 고객은 생성할 수 없다")
	void rejectsUnavailableAdministrator(CustomerStatus status) {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(admin(status)));

		assertHttpStatus(ADMIN_ID, HttpStatus.FORBIDDEN);

		verifyNoInteractions(accountService);
	}

	@Test
	@DisplayName("관리자 정보 조회에 실패하면 계좌 생성을 실행하지 않는다")
	void failsClosedWhenAdminLookupFails() {
		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("테스트 DB 조회 실패");

		when(customers.findById(ADMIN_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service.create(ADMIN_ID, request)).isSameAs(failure);

		verifyNoInteractions(accountService);
	}

	@Test
	@DisplayName("계좌 생성 상태 충돌을 숨기지 않고 전달한다")
	void propagatesAccountConflict() {
		InsurerAccountConflictException failure = new InsurerAccountConflictException("기존 법인 정보 불일치");

		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(admin(CustomerStatus.ACTIVE)));
		when(accountService.create(request)).thenThrow(failure);

		assertThatThrownBy(() -> service.create(ADMIN_ID, request)).isSameAs(failure);
	}

	private void assertHttpStatus(Long administratorId, HttpStatus expected) {
		assertThatThrownBy(() -> service.create(administratorId, request)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode()).isEqualTo(expected));
	}

	private BankCustomer admin(CustomerStatus status) {
		BankCustomer administrator = TestFixtures.customer(ADMIN_ID, status, CustomerType.INDIVIDUAL);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);

		return administrator;
	}
}