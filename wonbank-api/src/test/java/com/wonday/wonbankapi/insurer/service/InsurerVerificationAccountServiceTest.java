package com.wonday.wonbankapi.insurer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerVerificationAccountResponse;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험사 인증 전용 계좌 생성 서비스")
class InsurerVerificationAccountServiceTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long ACCOUNT_ID = 10L;

	private static final String BANK_CODE = "020";
	private static final String LOGIN_ID = "insurer01";
	private static final String PASSWORD = "TestPassword123!";
	private static final String PASSWORD_HASH = "test-only-encoded-password";
	private static final String NAME = "테스트 보험사";
	private static final String PHONE = "0212345678";

	private static final String ACCOUNT_NUMBER = "1005123456789";
	private static final String SECOND_ACCOUNT_NUMBER = "1005987654321";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private PasswordEncoder passwordEncoder;

	@Mock
	private AccountNumberGenerator numberGenerator;

	@Mock
	private PlatformTransactionManager transactionManager;

	private final AccountNumberCrypto accountCrypto = TestFixtures.crypto();

	private final InsurerVerificationAccountRequest request = new InsurerVerificationAccountRequest(LOGIN_ID, PASSWORD,
		NAME, PHONE);

	private InsurerVerificationAccountService service;

	@BeforeEach
	void setUp() {
		when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(
			invocation -> new SimpleTransactionStatus());

		service = new InsurerVerificationAccountService(customers, accounts, passwordEncoder, numberGenerator,
			accountCrypto, TestFixtures.CLOCK, transactionManager, BANK_CODE);
	}

	@Test
	@DisplayName("신규 법인과 잔액 0원의 인증 계좌를 생성한다")
	void createsCustomerAndAccount() {
		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.empty());

		when(passwordEncoder.encode(PASSWORD)).thenReturn(PASSWORD_HASH);

		when(customers.saveAndFlush(any(BankCustomer.class))).thenAnswer(invocation -> {
			BankCustomer customer = invocation.getArgument(0);
			ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);
			return customer;
		});

		stubAccountCreation();

		InsurerVerificationAccountResponse response = service.create(request);

		ArgumentCaptor<BankCustomer> customerCaptor = ArgumentCaptor.forClass(BankCustomer.class);
		verify(customers).saveAndFlush(customerCaptor.capture());

		BankCustomer savedCustomer = customerCaptor.getValue();

		assertThat(savedCustomer.getCustomerType()).isEqualTo(CustomerType.CORPORATE);
		assertThat(savedCustomer.getCustomerRole()).isEqualTo(CustomerRole.CUSTOMER);
		assertThat(savedCustomer.passwordHash()).isEqualTo(PASSWORD_HASH).isNotEqualTo(PASSWORD);
		assertThat(savedCustomer.getName()).isEqualTo(NAME);
		assertThat(savedCustomer.getPhone()).isEqualTo(PHONE);

		ArgumentCaptor<BankAccount> accountCaptor = ArgumentCaptor.forClass(BankAccount.class);
		verify(accounts).saveAndFlush(accountCaptor.capture());

		BankAccount savedAccount = accountCaptor.getValue();

		assertThat(savedAccount.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(savedAccount.getAccountType()).isEqualTo(AccountType.INSURER_VERIFICATION);
		assertThat(savedAccount.getBalance()).isZero();
		assertThat(savedAccount.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(savedAccount.getCurrency()).isEqualTo("KRW");

		String ciphertext = (String)ReflectionTestUtils.getField(savedAccount, "accountNumberCiphertext");

		assertThat(accountCrypto.decrypt(BANK_CODE, ciphertext)).isEqualTo(ACCOUNT_NUMBER);

		assertThat(ReflectionTestUtils.getField(savedAccount, "accountNumberHmac")).isEqualTo(
			accountCrypto.fingerprint(BANK_CODE, ACCOUNT_NUMBER));

		assertThat(response.customerRef()).isEqualTo(savedCustomer.getCustomerRef());
		assertThat(response.accountRef()).isEqualTo(savedAccount.getAccountRef());
		assertThat(response.bankCode()).isEqualTo(BANK_CODE);
		assertThat(response.lastFour()).isEqualTo("6789");
		assertThat(response.accountCreated()).isTrue();

		verify(numberGenerator).generate(DepositType.CORPORATE_FREE_DEPOSIT);
		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("기존 법인 고객에게 계좌만 없으면 고객을 다시 생성하지 않는다")
	void createsAccountForExistingCustomer() {
		BankCustomer customer = corporateCustomer();

		stubExistingCustomer(customer);
		stubAccountCreation();

		InsurerVerificationAccountResponse response = service.create(request);

		assertThat(response.customerRef()).isEqualTo(customer.getCustomerRef());
		assertThat(response.accountCreated()).isTrue();

		verify(customers, never()).saveAndFlush(any());
		verify(passwordEncoder, never()).encode(any());
		verify(accounts).saveAndFlush(any(BankAccount.class));
	}

	@Test
	@DisplayName("기존 활성 계좌를 재사용하고 잔액을 변경하지 않는다")
	void reusesExistingAccountWithoutChangingBalance() {
		BankCustomer customer = corporateCustomer();
		BankAccount existing = account(customer, ACCOUNT_NUMBER, ACCOUNT_ID);
		existing.credit(100L);

		stubExistingCustomer(customer);

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of(existing));

		InsurerVerificationAccountResponse response = service.create(request);

		assertThat(response.accountRef()).isEqualTo(existing.getAccountRef());
		assertThat(response.accountCreated()).isFalse();
		assertThat(existing.getBalance()).isEqualTo(100L);

		verify(customers, never()).saveAndFlush(any());
		verify(accounts, never()).saveAndFlush(any());
		verify(passwordEncoder, never()).encode(any());
		verifyNoInteractions(numberGenerator);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"INDIVIDUAL", "SYSTEM"})
	@DisplayName("기존 로그인 ID가 법인 고객의 것이 아니면 거부한다")
	void rejectsNonCorporateCustomer(CustomerType type) {
		BankCustomer customer = corporateCustomer();
		ReflectionTestUtils.setField(customer, "customerType", type);

		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.of(customer));

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(accounts, passwordEncoder, numberGenerator);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("기존 법인이 정지·해지 상태이면 거부한다")
	void rejectsUnavailableCustomer(CustomerStatus status) {
		BankCustomer customer = corporateCustomer();
		ReflectionTestUtils.setField(customer, "status", status);

		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.of(customer));

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(accounts, passwordEncoder, numberGenerator);
	}

	@Test
	@DisplayName("기존 법인의 비밀번호가 다르면 정보나 계좌를 변경하지 않는다")
	void rejectsDifferentPassword() {
		BankCustomer customer = corporateCustomer();

		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.of(customer));
		when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH)).thenReturn(false);

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verify(customers, never()).saveAndFlush(any());
		verify(passwordEncoder, never()).encode(any());
		verifyNoInteractions(accounts, numberGenerator);
	}

	@ParameterizedTest
	@ValueSource(strings = {"name", "phone"})
	@DisplayName("기존 법인의 이름·전화번호가 다르면 덮어쓰지 않고 거부한다")
	void rejectsDifferentCustomerInformation(String field) {
		BankCustomer customer = corporateCustomer();

		ReflectionTestUtils.setField(customer, field, field.equals("name") ? "다른 보험사" : "01000000000");

		stubExistingCustomer(customer);

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verify(customers, never()).saveAndFlush(any());
		verifyNoInteractions(accounts, numberGenerator);
	}

	@Test
	@DisplayName("인증 계좌가 여러 개면 임의로 선택하지 않고 거부한다")
	void rejectsMultipleVerificationAccounts() {
		BankCustomer customer = corporateCustomer();
		stubExistingCustomer(customer);

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(
			List.of(account(customer, ACCOUNT_NUMBER, 10L), account(customer, SECOND_ACCOUNT_NUMBER, 11L)));

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verify(accounts, never()).saveAndFlush(any());
		verifyNoInteractions(numberGenerator);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("기존 계좌가 정지·폐쇄 상태이면 새 계좌를 자동 생성하지 않는다")
	void rejectsUnavailableAccount(AccountStatus status) {
		BankCustomer customer = corporateCustomer();
		BankAccount existing = account(customer, ACCOUNT_NUMBER, ACCOUNT_ID);

		ReflectionTestUtils.setField(existing, "status", status);

		if (status == AccountStatus.CLOSED) {
			ReflectionTestUtils.setField(existing, "closedAt", TestFixtures.nowUtc());
		}

		stubExistingCustomer(customer);

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of(existing));

		assertThatThrownBy(() -> service.create(request)).isInstanceOf(InsurerAccountConflictException.class);

		verify(accounts, never()).saveAndFlush(any());
		verifyNoInteractions(numberGenerator);
	}

	@ParameterizedTest
	@ValueSource(strings = {"uq_bank_customer_login", "wonbank_db.uq_bank_customer_login",
		"`wonbank_db`.`uq_bank_customer_login`"})
	@DisplayName("동시 고객 생성 충돌 후 새 트랜잭션에서 기존 계좌를 재조회한다")
	void retriesConcurrentCustomerCreation(String constraintName) {
		BankCustomer existingCustomer = corporateCustomer();
		BankAccount existingAccount = account(existingCustomer, ACCOUNT_NUMBER, ACCOUNT_ID);

		DataIntegrityViolationException duplicate = duplicate(constraintName);

		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.empty(),
			Optional.of(existingCustomer));
		when(passwordEncoder.encode(PASSWORD)).thenReturn(PASSWORD_HASH);
		when(customers.saveAndFlush(any(BankCustomer.class))).thenThrow(duplicate);

		when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH)).thenReturn(true);
		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of(existingAccount));

		InsurerVerificationAccountResponse response = service.create(request);

		assertThat(response.accountRef()).isEqualTo(existingAccount.getAccountRef());
		assertThat(response.accountCreated()).isFalse();

		verify(customers, times(2)).findForProvisioningByLoginId(LOGIN_ID);
		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager).commit(any(TransactionStatus.class));
		verifyNoInteractions(numberGenerator);

		ArgumentCaptor<TransactionDefinition> captor = ArgumentCaptor.forClass(TransactionDefinition.class);

		verify(transactionManager, times(2)).getTransaction(captor.capture());

		for (TransactionDefinition definition : captor.getAllValues()) {
			assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
		}
	}

	@Test
	@DisplayName("계좌번호 충돌은 새 번호로 재시도한다")
	void retriesAccountNumberCollision() {
		stubExistingCustomer(corporateCustomer());

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of());

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(ACCOUNT_NUMBER,
			SECOND_ACCOUNT_NUMBER);

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(duplicate("uq_bank_account_number"))
			.thenAnswer(invocation -> {
				BankAccount saved = invocation.getArgument(0);
				ReflectionTestUtils.setField(saved, "id", ACCOUNT_ID);
				return saved;
			});

		InsurerVerificationAccountResponse response = service.create(request);

		assertThat(response.accountCreated()).isTrue();
		assertThat(response.lastFour()).isEqualTo("4321");

		verify(numberGenerator, times(2)).generate(DepositType.CORPORATE_FREE_DEPOSIT);
		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("중복 오류가 계속되면 세 번까지만 시도하고 원래 오류를 전달한다")
	void limitsCollisionRetries() {
		stubExistingCustomer(corporateCustomer());

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of());

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(ACCOUNT_NUMBER);

		DataIntegrityViolationException failure = duplicate("uq_bank_account_number");

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(failure);

		assertThatThrownBy(() -> service.create(request)).isSameAs(failure);

		verify(accounts, times(3)).saveAndFlush(any(BankAccount.class));
		verify(transactionManager, times(3)).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("재시도 대상이 아닌 무결성 오류는 한 번만 실행하고 전달한다")
	void propagatesUnrelatedIntegrityFailure() {
		stubExistingCustomer(corporateCustomer());

		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of());
		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(ACCOUNT_NUMBER);

		DataIntegrityViolationException failure = duplicate("uq_bank_account_ref");

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(failure);

		assertThatThrownBy(() -> service.create(request)).isSameAs(failure);

		verify(accounts).saveAndFlush(any(BankAccount.class));
		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	private void stubExistingCustomer(BankCustomer customer) {
		when(customers.findForProvisioningByLoginId(LOGIN_ID)).thenReturn(Optional.of(customer));
		when(passwordEncoder.matches(PASSWORD, PASSWORD_HASH)).thenReturn(true);
	}

	private void stubAccountCreation() {
		when(accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION)).thenReturn(List.of());

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(ACCOUNT_NUMBER);

		when(accounts.saveAndFlush(any(BankAccount.class))).thenAnswer(invocation -> {
			BankAccount saved = invocation.getArgument(0);
			ReflectionTestUtils.setField(saved, "id", ACCOUNT_ID);
			return saved;
		});
	}

	private BankCustomer corporateCustomer() {
		BankCustomer customer = BankCustomer.createCorporateCustomer(LOGIN_ID, PASSWORD_HASH, NAME, PHONE,
			TestFixtures.nowUtc());

		ReflectionTestUtils.setField(customer, "id", CUSTOMER_ID);
		return customer;
	}

	private BankAccount account(BankCustomer owner, String number, Long id) {
		BankAccount account = BankAccount.openInsurerVerificationAccount(owner, BANK_CODE,
			accountCrypto.encrypt(BANK_CODE, number), accountCrypto.fingerprint(BANK_CODE, number),
			number.substring(number.length() - 4), TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "id", id);
		return account;
	}

	private DataIntegrityViolationException duplicate(String constraintName) {
		SQLException sqlException = new SQLException("테스트 중복 키", "23000", 1062);

		ConstraintViolationException cause = new ConstraintViolationException("테스트 제약 위반", sqlException,
			constraintName);

		return new DataIntegrityViolationException("테스트 무결성 오류", cause);
	}
}