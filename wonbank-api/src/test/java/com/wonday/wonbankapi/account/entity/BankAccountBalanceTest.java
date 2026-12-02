package com.wonday.wonbankapi.account.entity;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.exception.AccountBalanceException;
import com.wonday.wonbankapi.account.exception.AccountBalanceException.Reason;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("계좌 잔액 입출금")
class BankAccountBalanceTest {

	private BankAccount account;

	@BeforeEach
	void setUp() {
		account = TestFixtures.account(1L);
	}

	@Test
	@DisplayName("신규 계좌는 잔액 0원으로 시작한다")
	void startsWithZeroBalance() {
		assertThat(account.getBalance()).isZero();
	}

	@Test
	@DisplayName("입금하면 기존 잔액에 금액이 더해진다")
	void creditsBalance() {
		account.credit(100L);
		account.credit(1L);

		assertThat(account.getBalance()).isEqualTo(101L);
	}

	@Test
	@DisplayName("출금하면 기존 잔액에서 금액이 차감된다")
	void debitsBalance() {
		account.credit(100L);

		account.debit(1L);

		assertThat(account.getBalance()).isEqualTo(99L);
	}

	@Test
	@DisplayName("잔액 전액을 출금할 수 있다")
	void debitsEntireBalance() {
		account.credit(100L);

		account.debit(100L);

		assertThat(account.getBalance()).isZero();
	}

	@Test
	@DisplayName("잔액이 부족하면 출금하지 않고 기존 잔액을 유지한다")
	void rejectsInsufficientBalance() {
		account.credit(100L);

		assertThatThrownBy(() -> account.debit(101L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INSUFFICIENT_BALANCE));

		assertThat(account.getBalance()).isEqualTo(100L);
	}

	@Test
	@DisplayName("잔액 0원 계좌에서는 1원을 출금할 수 없다")
	void rejectsDebitFromZeroBalance() {
		assertThatThrownBy(() -> account.debit(1L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.INSUFFICIENT_BALANCE));

		assertThat(account.getBalance()).isZero();
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
	@DisplayName("0원 또는 음수 입금은 거부하고 잔액을 유지한다")
	void rejectsInvalidCreditAmount(long amount) {
		account.credit(100L);

		assertThatThrownBy(() -> account.credit(amount)).isInstanceOf(IllegalArgumentException.class);

		assertThat(account.getBalance()).isEqualTo(100L);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L, Long.MIN_VALUE})
	@DisplayName("0원 또는 음수 출금은 거부하고 잔액을 유지한다")
	void rejectsInvalidDebitAmount(long amount) {
		account.credit(100L);

		assertThatThrownBy(() -> account.debit(amount)).isInstanceOf(IllegalArgumentException.class);

		assertThat(account.getBalance()).isEqualTo(100L);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·폐쇄 계좌에는 입금할 수 없다")
	void rejectsCreditToInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);

		assertThatThrownBy(() -> account.credit(1L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.ACCOUNT_INACTIVE));

		assertThat(account.getBalance()).isZero();
	}

	@Test
	@DisplayName("잔액이 있는 정지 계좌에서도 출금할 수 없다")
	void rejectsDebitFromSuspendedAccount() {
		account.credit(100L);
		ReflectionTestUtils.setField(account, "status", AccountStatus.SUSPENDED);

		assertThatThrownBy(() -> account.debit(1L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.ACCOUNT_INACTIVE));

		assertThat(account.getBalance()).isEqualTo(100L);
	}

	@Test
	@DisplayName("폐쇄 계좌는 잔액 부족 검사 전에 입출금 불가로 거부한다")
	void rejectsDebitFromClosedAccount() {
		ReflectionTestUtils.setField(account, "status", AccountStatus.CLOSED);

		assertThatThrownBy(() -> account.debit(1L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.ACCOUNT_INACTIVE));

		assertThat(account.getBalance()).isZero();
	}

	@Test
	@DisplayName("잔액은 long 최댓값까지 입금할 수 있다")
	void acceptsMaximumBalance() {
		account.credit(Long.MAX_VALUE - 1L);

		account.credit(1L);

		assertThat(account.getBalance()).isEqualTo(Long.MAX_VALUE);
	}

	@Test
	@DisplayName("입금 결과가 long 범위를 초과하면 기존 잔액을 유지한다")
	void rejectsBalanceOverflow() {
		account.credit(Long.MAX_VALUE);

		assertThatThrownBy(() -> account.credit(1L)).isInstanceOfSatisfying(AccountBalanceException.class,
			exception -> assertThat(exception.getReason()).isEqualTo(Reason.BALANCE_LIMIT_EXCEEDED));

		assertThat(account.getBalance()).isEqualTo(Long.MAX_VALUE);
	}

	@Test
	@DisplayName("long 최댓값 잔액도 전액 출금할 수 있다")
	void debitsMaximumBalance() {
		account.credit(Long.MAX_VALUE);

		account.debit(Long.MAX_VALUE);

		assertThat(account.getBalance()).isZero();
	}
}