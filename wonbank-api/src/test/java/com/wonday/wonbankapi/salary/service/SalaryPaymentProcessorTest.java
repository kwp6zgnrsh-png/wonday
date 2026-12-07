package com.wonday.wonbankapi.salary.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository.SalaryGrantTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("급여 지급 처리 서비스 단위 테스트")
class SalaryPaymentProcessorTest {

	private static final String EMPLOYER_GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String WORKER_GRANT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final SalaryPaymentRequest REQUEST = request(120_000L);

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private SalaryPaymentControlService controlService;

	@Mock
	private BankEntryRepository entries;

	@Mock
	private TransactionOutboxService outboxService;

	@Captor
	private ArgumentCaptor<Iterable<BankEntry>> entryCaptor;

	private SalaryPaymentProcessor processor;
	private BankCustomer employer;
	private BankCustomer worker;
	private ExternalMemberLink employerLink;
	private ExternalMemberLink workerLink;
	private BankAccount source;
	private BankAccount destination;
	private AccountAccessGrant employerGrant;
	private AccountAccessGrant workerGrant;

	@BeforeEach
	void setUp() {
		processor = processorWithClock(TestFixtures.CLOCK);

		employer = TestFixtures.customer(1L);
		worker = TestFixtures.customer(2L);

		employerLink = createLink(10L, employer.getId(), "101");
		workerLink = createLink(20L, worker.getId(), "42");

		source = TestFixtures.account(employer.getId());
		destination = TestFixtures.account(worker.getId());

		ReflectionTestUtils.setField(source, "id", 100L);
		ReflectionTestUtils.setField(destination, "id", 200L);

		source.credit(500_000L);
		destination.credit(10_000L);

		employerGrant = createGrant(1_000L, EMPLOYER_GRANT_REF, employer, employerLink, source, Scope.SALARY_PAYMENT);

		workerGrant = createGrant(2_000L, WORKER_GRANT_REF, worker, workerLink, destination, Scope.SALARY_RECEIVE);
	}

	@ParameterizedTest
	@ValueSource(booleans = {false, true})
	@DisplayName("잠금 순서를 지키고 급여 거래·원장·outbox를 순서대로 저장한다")
	void paysWithConsistentLockOrder(boolean reverseIds) {
		if (reverseIds) {
			reverseEmployerIds();
		}

		prepareLockedGrants();
		assignTransactionIdOnSave();

		SalaryPaymentResponse response = processor.process(ServiceCode.FARM, REQUEST);

		assertThat(source.getBalance()).isEqualTo(380_000L);
		assertThat(destination.getBalance()).isEqualTo(130_000L);
		assertThat(source.getBalance() + destination.getBalance()).isEqualTo(510_000L);

		assertLockOrder();

		ArgumentCaptor<BankTransaction> transactionCaptor = ArgumentCaptor.forClass(BankTransaction.class);

		verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction saved = transactionCaptor.getValue();

		assertThat(saved.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(saved.getTransactionType()).isEqualTo(TransactionType.SALARY);
		assertThat(saved.getClientService().name()).isEqualTo("FARM");
		assertThat(saved.getBusinessReference()).isEqualTo("salary:789");
		assertThat(saved.getSourceAccountId()).isEqualTo(source.getId());
		assertThat(saved.getDestinationAccountId()).isEqualTo(destination.getId());
		assertThat(saved.getDebitGrantId()).isEqualTo(employerGrant.getId());
		assertThat(saved.getCreditGrantId()).isEqualTo(workerGrant.getId());
		assertThat(saved.getAmount()).isEqualTo(120_000L);
		assertThat(saved.getDepositorName()).isEqualTo(employer.getName());

		verify(entries).saveAllAndFlush(entryCaptor.capture());

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAmountSigned).containsExactly(-120_000L, 120_000L);

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAccountId)
			.containsExactly(source.getId(), destination.getId());

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(same(saved));
		writeOrder.verify(entries).saveAllAndFlush(any());
		writeOrder.verify(outboxService).recordSucceeded(same(saved));

		assertThat(response.workAssignmentId()).isEqualTo(789L);
		assertThat(response.transactionRef()).isEqualTo(saved.getTransactionRef());
		assertThat(response.employerAccountRef()).isEqualTo(source.getAccountRef());
		assertThat(response.workerAccountRef()).isEqualTo(destination.getAccountRef());
		assertThat(response.amount()).isEqualTo(120_000L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = "INSURANCE")
	@NullSource
	@DisplayName("농업 이외의 호출자는 저장소 조회 전에 거절한다")
	void rejectsNonFarmService(ServiceCode serviceCode) {
		assertHttpStatus(() -> processor.process(serviceCode, REQUEST), 403);

		verifyNoInteractions(customers, links, accounts, grants, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("서로 다른 농업 회원이 같은 원뱅킹 고객에 연결됐으면 지급하지 않는다")
	void rejectsSameBankCustomer() {
		ReflectionTestUtils.setField(worker, "id", employer.getId());

		prepareMemberTargets();

		assertRejectedWithoutWrites(409);

		verifyNoInteractions(customers, accounts, grants);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("고용주 또는 근로자가 비활성이면 지급하지 않는다")
	void rejectsInactiveCustomer(boolean employerSide) {
		prepareCustomers();

		BankCustomer target = employerSide ? employer : worker;

		ReflectionTestUtils.setField(target, "status", CustomerStatus.SUSPENDED);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts, grants);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("고용주 또는 근로자 연결이 철회됐으면 지급하지 않는다")
	void rejectsRevokedLink(boolean employerSide) {
		prepareLinks();

		ExternalMemberLink target = employerSide ? employerLink : workerLink;

		target.revoke(TestFixtures.nowUtc());

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("다른 연결에 속한 출금 동의는 계좌 잠금 전에 거절한다")
	void rejectsGrantForDifferentLink() {
		ReflectionTestUtils.setField(employerGrant, "linkId", 999L);

		prepareGrantTargets();

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts);
	}

	@ParameterizedTest
	@MethodSource("invalidGrantChanges")
	@DisplayName("양쪽 동의의 소유 관계·서비스·목적·버전·유효기간을 검사한다")
	void rejectsInvalidGrant(boolean employerSide, String field) {
		prepareLockedGrants();

		AccountAccessGrant target = employerSide ? employerGrant : workerGrant;

		Object value = switch (field) {
			case "customerId", "linkId", "accountId" -> 999L;
			case "serviceCode" -> ServiceCode.INSURANCE;
			case "scope" -> employerSide ? Scope.SALARY_RECEIVE : Scope.SALARY_PAYMENT;
			case "consentVersion" -> "v2";
			case "expiresAt", "revokedAt" -> TestFixtures.nowUtc();
			case "grantedAt" -> TestFixtures.nowUtc().plusSeconds(1);
			default -> throw new IllegalArgumentException(field);
		};

		ReflectionTestUtils.setField(target, field, value);

		assertRejectedWithoutWrites(403);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 입금 계좌가 개인용 계좌가 아니면 지급하지 않는다")
	void rejectsNonCustomerAccount(boolean employerSide) {
		prepareLockedGrants();

		BankAccount target = employerSide ? source : destination;

		ReflectionTestUtils.setField(target, "accountType", AccountType.INSURER_OPERATING);

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("고용주 잔액이 부족하면 거래·원장·이벤트를 저장하지 않는다")
	void rejectsInsufficientBalance() {
		prepareLockedGrants();

		assertHttpStatus(() -> processor.process(ServiceCode.FARM, request(600_000L)), 409);

		assertInitialBalances();
		assertNoWrites();
	}

	@Test
	@DisplayName("근로자 입금 한도를 초과하면 고용주에게서 출금하지 않는다")
	void rejectsDestinationOverflow() {
		prepareLockedGrants();

		destination.credit(Long.MAX_VALUE - 10_000L);

		assertHttpStatus(() -> processor.process(ServiceCode.FARM, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(500_000L);
		assertThat(destination.getBalance()).isEqualTo(Long.MAX_VALUE);

		assertNoWrites();
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("INSERT 대기 중 한쪽 동의라도 만료되면 출금·원장·이벤트를 생성하지 않는다")
	void rechecksExpiryAfterInsert(boolean employerSide) {
		Instant initialTime = TestFixtures.CLOCK.instant();
		AtomicReference<Instant> time = new AtomicReference<>(initialTime);

		Clock controlledClock = mock(Clock.class);

		when(controlledClock.withZone(ZoneOffset.UTC)).thenReturn(controlledClock);
		when(controlledClock.getZone()).thenReturn(ZoneOffset.UTC);
		when(controlledClock.instant()).thenAnswer(invocation -> time.get());

		processor = processorWithClock(controlledClock);

		AccountAccessGrant expiringGrant = employerSide ? employerGrant : workerGrant;

		ReflectionTestUtils.setField(expiringGrant, "expiresAt", TestFixtures.nowUtc().plusSeconds(1));

		prepareLockedGrants();

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction saved = invocation.getArgument(0);

			ReflectionTestUtils.setField(saved, "id", 501L);
			time.set(initialTime.plusSeconds(2));

			return saved;
		});

		assertHttpStatus(() -> processor.process(ServiceCode.FARM, REQUEST), 403);

		assertInitialBalances();

		verify(transactions, times(1)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("거래 최초 저장 실패 시 잔액·원장·이벤트를 변경하지 않는다")
	void transactionInsertFailureDoesNotChangeBalances() {
		prepareLockedGrants();

		IllegalStateException failure = new IllegalStateException("테스트용 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.FARM, REQUEST)).isSameAs(failure);

		assertInitialBalances();

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("원장 저장 실패를 전달하고 이벤트 저장은 실행하지 않는다")
	void propagatesEntrySaveFailure() {
		prepareLockedGrants();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 원장 저장 실패");

		when(entries.saveAllAndFlush(any())).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.FARM, REQUEST)).isSameAs(failure);

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("이벤트 저장 실패를 트랜잭션 호출부로 전달한다")
	void propagatesOutboxSaveFailure() {
		prepareLockedGrants();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 이벤트 저장 실패");

		when(outboxService.recordSucceeded(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.FARM, REQUEST)).isSameAs(failure);

		InOrder order = inOrder(entries, outboxService);

		order.verify(entries).saveAllAndFlush(any());
		order.verify(outboxService).recordSucceeded(any(BankTransaction.class));
	}

	private SalaryPaymentProcessor processorWithClock(Clock clock) {
		return new SalaryPaymentProcessor(customers, links, accounts, grants, transactions, entries, outboxService,
			clock, "020", controlService);
	}

	private static SalaryPaymentRequest request(long amount) {
		return new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT_REF, WORKER_GRANT_REF, amount);
	}

	private ExternalMemberLink createLink(Long id, Long customerId, String externalMemberId) {
		ExternalMemberLink created = new ExternalMemberLink(customerId, ServiceCode.FARM, externalMemberId,
			TestFixtures.nowUtc().minusDays(1));

		ReflectionTestUtils.setField(created, "id", id);

		return created;
	}

	private AccountAccessGrant createGrant(Long id, String grantRef, BankCustomer customer, ExternalMemberLink link,
		BankAccount account, Scope scope) {
		AccountAccessGrant created = new AccountAccessGrant(link.getId(), customer.getId(), ServiceCode.FARM,
			account.getId(), scope, "v1", TestFixtures.nowUtc().minusDays(1), null);

		ReflectionTestUtils.setField(created, "id", id);
		ReflectionTestUtils.setField(created, "grantRef", grantRef);

		return created;
	}

	private void reverseEmployerIds() {
		ReflectionTestUtils.setField(employer, "id", 3L);
		ReflectionTestUtils.setField(employerLink, "id", 30L);
		ReflectionTestUtils.setField(employerLink, "customerId", 3L);
		ReflectionTestUtils.setField(source, "id", 300L);
		ReflectionTestUtils.setField(source, "customerId", 3L);

		ReflectionTestUtils.setField(employerGrant, "id", 3_000L);
		ReflectionTestUtils.setField(employerGrant, "customerId", 3L);
		ReflectionTestUtils.setField(employerGrant, "linkId", 30L);
		ReflectionTestUtils.setField(employerGrant, "accountId", 300L);
	}

	private VerificationTarget memberTarget(Long linkId, Long customerId) {
		return new VerificationTarget() {
			@Override
			public Long getId() {
				return linkId;
			}

			@Override
			public Long getCustomerId() {
				return customerId;
			}
		};
	}

	private SalaryGrantTarget grantTarget(AccountAccessGrant grant) {
		Long id = grant.getId();
		Long accountId = grant.getAccountId();
		Long linkId = grant.getLinkId();

		return new SalaryGrantTarget() {
			@Override
			public Long getId() {
				return id;
			}

			@Override
			public Long getAccountId() {
				return accountId;
			}

			@Override
			public Long getLinkId() {
				return linkId;
			}
		};
	}

	private void prepareMemberTargets() {
		Map<String, VerificationTarget> rows = Map.of("101", memberTarget(employerLink.getId(), employer.getId()), "42",
			memberTarget(workerLink.getId(), worker.getId()));

		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(eq(ServiceCode.FARM),
			anyString())).thenAnswer(invocation -> {
			String memberId = invocation.getArgument(1);

			return Optional.ofNullable(rows.get(memberId));
		});
	}

	private void prepareCustomers() {
		prepareMemberTargets();

		Map<Long, BankCustomer> rows = Map.of(employer.getId(), employer, worker.getId(), worker);

		when(customers.findForAccountGrantById(anyLong())).thenAnswer(invocation -> {
			Long id = invocation.getArgument(0);

			return Optional.ofNullable(rows.get(id));
		});
	}

	private void prepareLinks() {
		prepareCustomers();

		Map<Long, ExternalMemberLink> rows = Map.of(employerLink.getId(), employerLink, workerLink.getId(), workerLink);

		when(links.findForGrantByIdAndCustomerId(anyLong(), anyLong())).thenAnswer(invocation -> {
			Long id = invocation.getArgument(0);
			Long ownerId = invocation.getArgument(1);

			return Optional.ofNullable(rows.get(id)).filter(row -> Objects.equals(row.getCustomerId(), ownerId));
		});
	}

	private void prepareGrantTargets() {
		prepareLinks();

		Map<String, SalaryGrantTarget> rows = Map.of(EMPLOYER_GRANT_REF, grantTarget(employerGrant), WORKER_GRANT_REF,
			grantTarget(workerGrant));

		Map<String, Long> owners = Map.of(EMPLOYER_GRANT_REF, employer.getId(), WORKER_GRANT_REF, worker.getId());

		when(grants.findSalaryTargetByGrantRefAndCustomerId(anyString(), anyLong())).thenAnswer(invocation -> {
			String ref = invocation.getArgument(0);
			Long ownerId = invocation.getArgument(1);

			if (!Objects.equals(owners.get(ref), ownerId)) {
				return Optional.empty();
			}

			return Optional.ofNullable(rows.get(ref));
		});
	}

	private void prepareAccounts() {
		prepareGrantTargets();

		Map<Long, BankAccount> rows = Map.of(source.getId(), source, destination.getId(), destination);

		when(accounts.findForBalanceChangeById(anyLong())).thenAnswer(invocation -> {
			Long id = invocation.getArgument(0);

			return Optional.ofNullable(rows.get(id));
		});
	}

	private void prepareLockedGrants() {
		prepareAccounts();

		Map<String, AccountAccessGrant> rows = Map.of(EMPLOYER_GRANT_REF, employerGrant, WORKER_GRANT_REF, workerGrant);

		when(grants.findForPaymentByGrantRefAndCustomerId(anyString(), anyLong())).thenAnswer(invocation -> {
			String ref = invocation.getArgument(0);
			Long ownerId = invocation.getArgument(1);

			return Optional.ofNullable(rows.get(ref)).filter(row -> Objects.equals(row.getCustomerId(), ownerId));
		});
	}

	private void assignTransactionIdOnSave() {
		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction saved = invocation.getArgument(0);

			if (saved.getId() == null) {
				assertInitialBalances();
				ReflectionTestUtils.setField(saved, "id", 501L);
			}

			return saved;
		});
	}

	private void assertLockOrder() {
		InOrder order = inOrder(customers, links, accounts, grants);

		List<BankCustomer> customerOrder = List.of(employer, worker)
			.stream()
			.sorted(Comparator.comparing(BankCustomer::getId))
			.toList();

		for (BankCustomer customer : customerOrder) {
			order.verify(customers).findForAccountGrantById(customer.getId());
		}

		List<ExternalMemberLink> linkOrder = List.of(employerLink, workerLink)
			.stream()
			.sorted(Comparator.comparing(ExternalMemberLink::getId))
			.toList();

		for (ExternalMemberLink link : linkOrder) {
			order.verify(links).findForGrantByIdAndCustomerId(link.getId(), link.getCustomerId());
		}

		List<BankAccount> accountOrder = List.of(source, destination)
			.stream()
			.sorted(Comparator.comparing(BankAccount::getId))
			.toList();

		for (BankAccount account : accountOrder) {
			order.verify(accounts).findForBalanceChangeById(account.getId());
		}

		List<AccountAccessGrant> grantOrder = List.of(employerGrant, workerGrant)
			.stream()
			.sorted(Comparator.comparing(AccountAccessGrant::getId))
			.toList();

		for (AccountAccessGrant grant : grantOrder) {
			order.verify(grants).findForPaymentByGrantRefAndCustomerId(grant.getGrantRef(), grant.getCustomerId());
		}
	}

	private void assertInitialBalances() {
		assertThat(source.getBalance()).isEqualTo(500_000L);
		assertThat(destination.getBalance()).isEqualTo(10_000L);
	}

	private void assertRejectedWithoutWrites(int expectedStatus) {
		assertHttpStatus(() -> processor.process(ServiceCode.FARM, REQUEST), expectedStatus);

		assertInitialBalances();
		assertNoWrites();
	}

	private void assertNoWrites() {
		verify(transactions, never()).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	static Stream<Arguments> invalidGrantChanges() {
		return Stream.of("customerId", "linkId", "accountId", "serviceCode", "scope", "consentVersion", "expiresAt",
				"revokedAt", "grantedAt")
			.flatMap(field -> Stream.of(Arguments.of(true, field), Arguments.of(false, field)));
	}
}