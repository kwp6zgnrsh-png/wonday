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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountResponse;
import com.wonday.wonbankapi.insurer.exception.InsurerAccountConflictException;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험사 공용 계좌 생성 서비스 단위 테스트")
class InsurerOperatingAccountServiceTest {

	private static final Long CUSTOMER_ID = 1L;

	private static final String CUSTOMER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String FIRST_NUMBER = "1005123456789";
	private static final String SECOND_NUMBER = "1005987654321";

	private static final InsurerOperatingAccountRequest REQUEST = new InsurerOperatingAccountRequest(CUSTOMER_REF);

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountNumberGenerator numberGenerator;

	@Mock
	private PlatformTransactionManager transactionManager;

	private final AccountNumberCrypto crypto = TestFixtures.crypto();

	private InsurerOperatingAccountService service;
	private BankCustomer owner;

	@BeforeEach
	void setUp() {
		service = new InsurerOperatingAccountService(customers, accounts, numberGenerator, crypto, TestFixtures.CLOCK,
			transactionManager, "020");

		owner = TestFixtures.customer(CUSTOMER_ID, CustomerStatus.ACTIVE, CustomerType.CORPORATE);

		ReflectionTestUtils.setField(owner, "customerRef", CUSTOMER_REF);

		when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(
			invocation -> new SimpleTransactionStatus());
	}

	@Test
	@DisplayName("기존 보험사 고객 아래에 잔액 0원인 공용 계좌를 생성한다")
	void createsOperatingAccount() {
		prepareNoExistingAccount();

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(FIRST_NUMBER);

		when(accounts.saveAndFlush(any(BankAccount.class))).thenAnswer(
			invocation -> savedAccount(invocation.getArgument(0)));

		InsurerOperatingAccountResponse response = service.create(REQUEST);

		ArgumentCaptor<BankAccount> captor = ArgumentCaptor.forClass(BankAccount.class);

		verify(accounts).saveAndFlush(captor.capture());

		BankAccount saved = captor.getValue();

		assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(saved.getAccountType()).isEqualTo(AccountType.INSURER_OPERATING);
		assertThat(saved.getStatus()).isEqualTo(AccountStatus.ACTIVE);
		assertThat(saved.getCurrency()).isEqualTo("KRW");
		assertThat(saved.getBankCode()).isEqualTo("020");
		assertThat(saved.getBalance()).isZero();
		assertThat(saved.getLastFour()).isEqualTo("6789");
		assertThat(saved.getOpenedAt()).isEqualTo(TestFixtures.nowUtc());

		String ciphertext = (String)ReflectionTestUtils.getField(saved, "accountNumberCiphertext");

		assertThat(ciphertext).isNotNull();
		assertThat(crypto.decrypt("020", ciphertext)).isEqualTo(FIRST_NUMBER);

		assertThat(ReflectionTestUtils.getField(saved, "accountNumberHmac")).isEqualTo(
			crypto.fingerprint("020", FIRST_NUMBER));

		assertThat(response.customerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(response.accountRef()).isEqualTo(saved.getAccountRef());
		assertThat(response.bankCode()).isEqualTo("020");
		assertThat(response.lastFour()).isEqualTo("6789");
		assertThat(response.accountCreated()).isTrue();

		// 기존 고객을 사용하므로 고객을 새로 저장하지 않는다.
		verify(customers, never()).saveAndFlush(any(BankCustomer.class));

		verify(transactionManager).commit(any());
		verify(transactionManager, never()).rollback(any());
	}

	@Test
	@DisplayName("기존 공용 계좌가 있으면 계좌와 잔액을 유지한다")
	void reusesExistingOperatingAccount() {
		prepareOwner();

		BankAccount existing = operatingAccount();
		existing.credit(50_000L);

		stubExistingAccounts(List.of(existing));

		InsurerOperatingAccountResponse response = service.create(REQUEST);

		assertThat(response.accountCreated()).isFalse();
		assertThat(response.accountRef()).isEqualTo(existing.getAccountRef());
		assertThat(response.customerRef()).isEqualTo(CUSTOMER_REF);
		assertThat(existing.getBalance()).isEqualTo(50_000L);

		verifyNoInteractions(numberGenerator);

		verify(accounts, never()).saveAndFlush(any(BankAccount.class));
	}

	@Test
	@DisplayName("기존 인증 계좌와 구분하여 공용 계좌 유형으로 조회한다")
	void searchesOnlyOperatingAccountType() {
		prepareOwner();

		BankAccount existing = operatingAccount();
		stubExistingAccounts(List.of(existing));

		service.create(REQUEST);

		verify(accounts).findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID, AccountType.INSURER_OPERATING);

		verify(accounts, never()).findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID,
			AccountType.INSURER_VERIFICATION);
	}

	@Test
	@DisplayName("보험사 고객이 없으면 404를 반환하고 계좌를 저장하지 않는다")
	void rejectsMissingCustomer() {
		when(customers.findForProvisioningByCustomerRef(CUSTOMER_REF)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(404));

		verifyNoInteractions(accounts, numberGenerator);
		verify(transactionManager).rollback(any());
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"INDIVIDUAL", "SYSTEM"})
	@DisplayName("법인 고객이 아니면 공용 계좌를 생성할 수 없다")
	void rejectsNonCorporateCustomer(CustomerType type) {
		ReflectionTestUtils.setField(owner, "customerType", type);
		prepareOwner();

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(accounts, numberGenerator);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴한 법인 고객은 공용 계좌를 생성할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(owner, "status", status);
		prepareOwner();

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(accounts, numberGenerator);
	}

	@Test
	@DisplayName("공용 계좌가 여러 개면 임의 선택하지 않고 충돌로 거절한다")
	void rejectsMultipleOperatingAccounts() {
		prepareOwner();

		stubExistingAccounts(List.of(operatingAccount(), operatingAccount()));

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(numberGenerator);
		verify(accounts, never()).saveAndFlush(any(BankAccount.class));
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("기존 공용 계좌가 정지 또는 해지 상태면 새 계좌를 만들지 않는다")
	void rejectsInactiveExistingAccount(AccountStatus status) {
		prepareOwner();

		BankAccount existing = operatingAccount();
		ReflectionTestUtils.setField(existing, "status", status);

		stubExistingAccounts(List.of(existing));

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(numberGenerator);
		verify(accounts, never()).saveAndFlush(any(BankAccount.class));
	}

	@ParameterizedTest
	@ValueSource(strings = {"currency", "bankCode"})
	@DisplayName("기존 공용 계좌의 통화나 은행 코드가 다르면 거절한다")
	void rejectsIncompatibleExistingAccount(String field) {
		prepareOwner();

		BankAccount existing = operatingAccount();

		ReflectionTestUtils.setField(existing, field, "currency".equals(field) ? "USD" : "004");

		stubExistingAccounts(List.of(existing));

		assertThatThrownBy(() -> service.create(REQUEST)).isInstanceOf(InsurerAccountConflictException.class);

		verifyNoInteractions(numberGenerator);
		verify(accounts, never()).saveAndFlush(any(BankAccount.class));
	}

	@ParameterizedTest
	@ValueSource(strings = {"uq_bank_account_number", "'wonbank_db.uq_bank_account_number'",
		"`uq_bank_account_number`"})
	@DisplayName("계좌번호 충돌은 롤백 후 새 트랜잭션에서 다른 번호로 재시도한다")
	void retriesAccountNumberCollision(String constraintName) {
		prepareNoExistingAccount();

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(FIRST_NUMBER, SECOND_NUMBER);

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(integrityViolation(constraintName))
			.thenAnswer(invocation -> savedAccount(invocation.getArgument(0)));

		InsurerOperatingAccountResponse response = service.create(REQUEST);

		assertThat(response.accountCreated()).isTrue();
		assertThat(response.lastFour()).isEqualTo("4321");

		verify(customers, times(2)).findForProvisioningByCustomerRef(CUSTOMER_REF);

		verify(numberGenerator, times(2)).generate(DepositType.CORPORATE_FREE_DEPOSIT);

		verify(transactionManager).rollback(any());
		verify(transactionManager).commit(any());

		ArgumentCaptor<TransactionDefinition> definitions = ArgumentCaptor.forClass(TransactionDefinition.class);

		verify(transactionManager, times(2)).getTransaction(definitions.capture());

		for (TransactionDefinition definition : definitions.getAllValues()) {
			assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
		}
	}

	@Test
	@DisplayName("계좌번호 충돌이 계속되면 총 세 번 시도 후 실패를 전달한다")
	void limitsCollisionRetries() {
		prepareNoExistingAccount();

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(FIRST_NUMBER);

		DataIntegrityViolationException failure = integrityViolation("uq_bank_account_number");

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(failure);

		assertThatThrownBy(() -> service.create(REQUEST)).isSameAs(failure);

		verify(accounts, times(3)).saveAndFlush(any(BankAccount.class));

		verify(transactionManager, times(3)).rollback(any());
		verify(transactionManager, never()).commit(any());
	}

	@Test
	@DisplayName("계좌번호 외의 무결성 오류는 재시도하지 않는다")
	void doesNotRetryOtherIntegrityFailures() {
		prepareNoExistingAccount();

		when(numberGenerator.generate(DepositType.CORPORATE_FREE_DEPOSIT)).thenReturn(FIRST_NUMBER);

		DataIntegrityViolationException failure = integrityViolation("uq_bank_account_ref");

		when(accounts.saveAndFlush(any(BankAccount.class))).thenThrow(failure);

		assertThatThrownBy(() -> service.create(REQUEST)).isSameAs(failure);

		verify(accounts, times(1)).saveAndFlush(any(BankAccount.class));

		verify(transactionManager, times(1)).rollback(any());
		verify(transactionManager, never()).commit(any());
	}

	private void prepareOwner() {
		when(customers.findForProvisioningByCustomerRef(CUSTOMER_REF)).thenReturn(Optional.of(owner));
	}

	private void stubExistingAccounts(List<BankAccount> existing) {
		when(
			accounts.findByCustomerIdAndAccountTypeOrderByIdAsc(CUSTOMER_ID, AccountType.INSURER_OPERATING)).thenReturn(
			existing);
	}

	private void prepareNoExistingAccount() {
		prepareOwner();
		stubExistingAccounts(List.of());
	}

	private BankAccount operatingAccount() {
		BankAccount account = BankAccount.openInsurerOperatingAccount(owner, "020", crypto.encrypt("020", FIRST_NUMBER),
			crypto.fingerprint("020", FIRST_NUMBER), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(account, "id", 101L);

		return account;
	}

	private BankAccount savedAccount(BankAccount account) {
		ReflectionTestUtils.setField(account, "id", 101L);
		return account;
	}

	private DataIntegrityViolationException integrityViolation(String constraintName) {
		SQLException sqlException = new SQLException("테스트용 중복 오류", "23000", 1062);

		ConstraintViolationException cause = new ConstraintViolationException("테스트용 제약 위반", sqlException,
			constraintName);

		return new DataIntegrityViolationException("테스트용 무결성 오류", cause);
	}
}