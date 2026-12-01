package com.wonday.wonbankapi.account.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.dto.AccountOpenResponse;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("고객 계좌 개설 서비스 단위 테스트")
class AccountOpenServiceTest {

	@Mock private BankAccountRepository accounts;
	@Mock private BankCustomerRepository customers;
	@Mock private AccountNumberGenerator generator;
	private final AccountNumberCrypto crypto = TestFixtures.crypto();
	private AccountOpenService service;

	@BeforeEach
	void setUp() {
		service = new AccountOpenService(accounts, customers, generator, crypto, TestFixtures.CLOCK, "020");
	}

	@Test
	@DisplayName("고객 명의로 잔액 0원의 계좌를 만들고 계좌번호는 암호문과 HMAC으로 저장한다")
	void opensAccountWithEncryptedNumberAndZeroBalance() {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L)));
		when(generator.generate(DepositType.SAVINGS_DEPOSIT)).thenReturn(TestFixtures.ACCOUNT_NUMBER);
		when(accounts.saveAndFlush(any(BankAccount.class))).thenAnswer(invocation -> invocation.getArgument(0));

		AccountOpenResponse response = service.open(1L);

		ArgumentCaptor<BankAccount> captor = ArgumentCaptor.forClass(BankAccount.class);
		verify(accounts).saveAndFlush(captor.capture());
		BankAccount saved = captor.getValue();
		assertThat(saved.getCustomerId()).isEqualTo(1L);
		assertThat(saved.getBalance()).isZero();
		assertThat(saved.getAccountType()).isEqualTo(AccountType.CUSTOMER);
		assertThat(saved.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(saved.getCurrency()).isEqualTo("KRW");
		assertThat(saved.getLastFour()).isEqualTo("6789");
		assertThat(saved.getOpenedAt()).isEqualTo(TestFixtures.nowUtc());
		String ciphertext = (String)ReflectionTestUtils.getField(saved, "accountNumberCiphertext");
		assertThat(ciphertext).isNotEqualTo(TestFixtures.ACCOUNT_NUMBER);
		assertThat(crypto.decrypt("020", ciphertext)).isEqualTo(TestFixtures.ACCOUNT_NUMBER);
		assertThat(ReflectionTestUtils.getField(saved, "accountNumberHmac"))
			.isEqualTo(crypto.fingerprint("020", TestFixtures.ACCOUNT_NUMBER));
		assertThat(response.accountNumber()).isEqualTo("1002-123-456789");
		assertThat(response.toString()).doesNotContain(response.accountNumber());
	}

	@Test
	@DisplayName("DB에 없는 고객은 401로 거부하고 계좌번호를 생성하지 않는다")
	void rejectsMissingCustomer() {
		when(customers.findById(1L)).thenReturn(Optional.empty());
		assertRejected(HttpStatus.UNAUTHORIZED);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴한 고객의 계좌 개설을 거부한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L, status, CustomerType.INDIVIDUAL)));
		assertRejected(HttpStatus.FORBIDDEN);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("법인과 시스템 고객은 개인 계좌 개설 API를 사용할 수 없다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		when(customers.findById(1L)).thenReturn(Optional.of(TestFixtures.customer(1L, CustomerStatus.ACTIVE, type)));
		assertRejected(HttpStatus.FORBIDDEN);
	}

	private void assertRejected(HttpStatus expectedStatus) {
		assertThatThrownBy(() -> service.open(1L)).isInstanceOfSatisfying(ResponseStatusException.class,
			error -> assertThat(error.getStatusCode()).isEqualTo(expectedStatus));
		verifyNoInteractions(accounts, generator);
	}
}
