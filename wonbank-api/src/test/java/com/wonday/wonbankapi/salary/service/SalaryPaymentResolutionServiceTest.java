package com.wonday.wonbankapi.salary.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResolutionResponse;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResolutionResponse.Status;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;
import com.wonday.wonbankapi.salary.entity.SalaryPaymentControl;
import com.wonday.wonbankapi.salary.repository.SalaryPaymentControlRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@DisplayName("급여 지급 시도 정리 서비스 단위 테스트")
class SalaryPaymentResolutionServiceTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String EMPLOYER_GRANT = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String WORKER_GRANT = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String SOURCE_REF = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";

	private static final String DESTINATION_REF = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

	private static final SalaryPaymentRequest REQUEST = new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT,
		WORKER_GRANT, 120_000L, 1L);

	private final SalaryPaymentControlService controlService = mock(SalaryPaymentControlService.class);

	private final SalaryPaymentControlRepository controls = mock(SalaryPaymentControlRepository.class);

	private final BankTransactionRepository transactions = mock(BankTransactionRepository.class);

	private final BankAccountRepository accounts = mock(BankAccountRepository.class);

	private final AccountAccessGrantRepository grants = mock(AccountAccessGrantRepository.class);

	private final ExternalMemberLinkRepository links = mock(ExternalMemberLinkRepository.class);

	private final EntityManager entityManager = mock(EntityManager.class);

	private final SalaryPaymentResolutionService service = new SalaryPaymentResolutionService(controlService, controls,
		transactions, accounts, grants, links, entityManager,
		Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));

	private SalaryPaymentControl control;
	private ExternalMemberLink employerLink;

	@BeforeEach
	void setUp() {
		control = SalaryPaymentControl.create(789L, "101", "42", 120_000L, NOW.minusMinutes(1));

		when(controlService.lock(any(SalaryPaymentRequest.class))).thenReturn(control);

		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.FARM,
			TransactionType.SALARY, "salary:789")).thenReturn(Optional.empty());
	}

	@Test
	@DisplayName("제어 행 잠금 후 거래가 없으면 이전 시도를 차단한다")
	void blocksAttemptWhenNoTransactionExists() {
		control.bindAttempt(1L, "101", "42", 120_000L, EMPLOYER_GRANT, WORKER_GRANT, NOW.minusSeconds(10));

		SalaryPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);
		assertThat(result.payment()).isNull();

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getEmployerGrantRef()).isNull();
		assertThat(control.getWorkerGrantRef()).isNull();

		InOrder order = inOrder(controlService, transactions, controls);

		order.verify(controlService).lock(REQUEST);
		order.verify(transactions)
			.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.FARM, TransactionType.SALARY,
				"salary:789");
		order.verify(controls).flush();
	}

	@Test
	@DisplayName("기존 지급 요청이 도착하기 전에도 이전 시도를 차단할 수 있다")
	void blocksAttemptBeforePaymentArrives() {
		resolve();

		assertThat(control.getAttemptNumber()).isEqualTo(2L);

		assertThatThrownBy(
			() -> control.bindAttempt(1L, "101", "42", 120_000L, EMPLOYER_GRANT, WORKER_GRANT, NOW)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("정리 요청을 반복해도 다음 시도 번호가 중복 증가하지 않는다")
	void resolvesRepeatedlyWithoutAdvancingAgain() {
		SalaryPaymentResolutionResponse first = resolve();
		SalaryPaymentResolutionResponse second = resolve();

		assertThat(second).isEqualTo(first);
		assertThat(control.getAttemptNumber()).isEqualTo(2L);
	}

	@Test
	@DisplayName("이미 지급됐다면 동의와 연결이 철회돼도 기존 성공 결과를 반환한다")
	void returnsPaidResultAfterRevocation() {
		BankTransaction transaction = preparePaidTransaction();

		SalaryPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.PAID);
		assertThat(result.nextAttemptNumber()).isNull();
		assertThat(control.getAttemptNumber()).isEqualTo(1L);

		SalaryPaymentResponse payment = Objects.requireNonNull(result.payment());

		assertThat(payment.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(payment.employerAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(payment.workerAccountRef()).isEqualTo(DESTINATION_REF);
		assertThat(payment.amount()).isEqualTo(120_000L);

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("기존 거래가 성공으로 확정되지 않았다면 시도를 차단하지 않는다")
	void rejectsUnconfirmedTransaction() {
		BankTransaction transaction = transaction();

		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.FARM,
			TransactionType.SALARY, "salary:789")).thenReturn(Optional.of(transaction));

		assertStatus(this::resolve, 409);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("과거 성공 거래의 지급 당사자가 다르면 결과를 반환하지 않는다")
	void rejectsDifferentHistoricalOwner() {
		preparePaidTransaction();

		ReflectionTestUtils.setField(employerLink, "externalMemberId", "another-member");

		assertStatus(this::resolve, 409);
		assertThat(control.getAttemptNumber()).isEqualTo(1L);
	}

	@Test
	@DisplayName("허용하지 않은 미래 시도는 거래 조회 전에 거절한다")
	void rejectsFutureAttempt() {
		SalaryPaymentRequest future = new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT, WORKER_GRANT,
			120_000L, 2L);

		assertStatus(() -> service.resolve(ServiceCode.FARM, future), 409);

		verifyNoInteractions(transactions);
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = "INSURANCE")
	@NullSource
	@DisplayName("농업 이외 호출자는 제어 행 조회 전에 거절한다")
	void rejectsOtherService(ServiceCode serviceCode) {
		assertStatus(() -> service.resolve(serviceCode, REQUEST), 403);

		verifyNoInteractions(controlService, transactions, controls);
	}

	private SalaryPaymentResolutionResponse resolve() {
		return service.resolve(ServiceCode.FARM, REQUEST);
	}

	private BankTransaction preparePaidTransaction() {
		BankTransaction transaction = transaction();
		transaction.succeed(NOW.minusSeconds(5));

		employerLink = new ExternalMemberLink(11L, ServiceCode.FARM, "101", NOW.minusDays(1));

		ExternalMemberLink workerLink = new ExternalMemberLink(12L, ServiceCode.FARM, "42", NOW.minusDays(1));

		employerLink.revoke(NOW.minusSeconds(1));
		workerLink.revoke(NOW.minusSeconds(1));

		AccountAccessGrant employerGrant = new AccountAccessGrant(101L, 11L, ServiceCode.FARM, 21L,
			Scope.SALARY_PAYMENT, "v1", NOW.minusDays(1), null);

		AccountAccessGrant workerGrant = new AccountAccessGrant(102L, 12L, ServiceCode.FARM, 22L, Scope.SALARY_RECEIVE,
			"v1", NOW.minusDays(1), null);

		employerGrant.revoke(NOW.minusSeconds(1));
		workerGrant.revoke(NOW.minusSeconds(1));

		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.FARM,
			TransactionType.SALARY, "salary:789")).thenReturn(Optional.of(transaction));

		when(grants.findById(31L)).thenReturn(Optional.of(employerGrant));
		when(grants.findById(32L)).thenReturn(Optional.of(workerGrant));

		when(links.findById(101L)).thenReturn(Optional.of(employerLink));
		when(links.findById(102L)).thenReturn(Optional.of(workerLink));

		when(accounts.findByIdIn(List.of(21L, 22L))).thenReturn(
			List.of(accountRef(21L, SOURCE_REF), accountRef(22L, DESTINATION_REF)));

		return transaction;
	}

	private static BankTransaction transaction() {
		return BankTransaction.requestSalaryPayment(789L, 21L, 22L, 31L, 32L, 120_000L, "급여", NOW.minusSeconds(10));
	}

	private static AccountRefView accountRef(Long id, String reference) {
		return new AccountRefView() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public String getAccountRef() {
				return reference;
			}
		};
	}

	private static void assertStatus(Runnable action, int status) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(status));
	}
}