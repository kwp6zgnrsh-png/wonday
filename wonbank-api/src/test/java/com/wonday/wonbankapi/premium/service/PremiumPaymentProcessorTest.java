package com.wonday.wonbankapi.premium.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository.PaymentTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 수납 처리 서비스 단위 테스트")
class PremiumPaymentProcessorTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long INSURER_ID = 2L;
	private static final Long LINK_ID = 10L;
	private static final Long GRANT_ID = 30L;

	private static final String GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final PremiumPaymentRequest REQUEST = new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L);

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
	private BankEntryRepository entries;

	@Mock
	private TransactionOutboxService outboxService;

	@Captor
	private ArgumentCaptor<Iterable<BankEntry>> entryCaptor;

	@Mock
	private PremiumPaymentControlService controls;

	private PremiumPaymentProcessor processor;
	private BankCustomer customer;
	private BankCustomer insurer;
	private ExternalMemberLink link;
	private AccountAccessGrant grant;
	private BankAccount source;
	private BankAccount destination;

	@BeforeEach
	void setUp() {
		processor = processorWithClock(TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);

		insurer = TestFixtures.customer(INSURER_ID, CustomerStatus.ACTIVE, CustomerType.CORPORATE);

		link = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.INSURANCE, "42", TestFixtures.nowUtc().minusDays(1));

		ReflectionTestUtils.setField(link, "id", LINK_ID);

		source = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(source, "id", 101L);
		source.credit(20_000L);

		AccountNumberCrypto crypto = TestFixtures.crypto();
		String number = "1005123456789";

		destination = BankAccount.openInsurerOperatingAccount(insurer, "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(destination, "id", 102L);
		ReflectionTestUtils.setField(destination, "accountRef", INSURER_REF);

		destination.credit(200L);

		grant = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.INSURANCE, source.getId(),
			Scope.PREMIUM_PAYMENT, "v1", TestFixtures.nowUtc().minusDays(1), null);

		ReflectionTestUtils.setField(grant, "id", GRANT_ID);
		ReflectionTestUtils.setField(grant, "grantRef", GRANT_REF);
	}

	@ParameterizedTest
	@ValueSource(longs = {101L, 103L})
	@DisplayName("잠금 순서를 지키고 보험료 거래·원장·outbox를 순서대로 저장한다")
	void collectsPremiumWithConsistentLockOrder(long sourceId) {
		ReflectionTestUtils.setField(source, "id", sourceId);
		ReflectionTestUtils.setField(grant, "accountId", sourceId);

		prepareEligibleResources();
		assignTransactionIdOnSave();

		PremiumPaymentResponse response = processor.process(ServiceCode.INSURANCE, REQUEST);

		assertThat(source.getBalance()).isEqualTo(10_000L);
		assertThat(destination.getBalance()).isEqualTo(10_200L);

		InOrder lockOrder = inOrder(controls, customers, links, accounts, grants);

		lockOrder.verify(controls).bindForPayment(REQUEST);
		lockOrder.verify(customers).findForAccountGrantById(CUSTOMER_ID);
		lockOrder.verify(links).findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID);
		lockOrder.verify(accounts).findForBalanceChangeById(Math.min(sourceId, destination.getId()));
		lockOrder.verify(accounts).findForBalanceChangeById(Math.max(sourceId, destination.getId()));
		lockOrder.verify(grants).findForPaymentByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID);

		ArgumentCaptor<BankTransaction> transactionCaptor = ArgumentCaptor.forClass(BankTransaction.class);

		verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction saved = transactionCaptor.getValue();

		assertThat(saved.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(saved.getTransactionType()).isEqualTo(TransactionType.PREMIUM);
		assertThat(saved.getBusinessReference()).isEqualTo("premium:123:1");
		assertThat(saved.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(saved.getDestinationAccountId()).isEqualTo(destination.getId());
		assertThat(saved.getDebitGrantId()).isEqualTo(GRANT_ID);
		assertThat(saved.getAmount()).isEqualTo(10_000L);
		assertThat(saved.getDepositorName()).isEqualTo(customer.getName());

		verify(entries).saveAllAndFlush(entryCaptor.capture());

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAmountSigned).containsExactly(-10_000L, 10_000L);

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAccountId)
			.containsExactly(sourceId, destination.getId());

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(same(saved));
		writeOrder.verify(entries).saveAllAndFlush(any());
		writeOrder.verify(outboxService).recordSucceeded(same(saved));

		assertThat(response.contractId()).isEqualTo(123L);
		assertThat(response.installmentNumber()).isEqualTo(1L);
		assertThat(response.transactionRef()).isEqualTo(saved.getTransactionRef());
		assertThat(response.sourceAccountRef()).isEqualTo(source.getAccountRef());
		assertThat(response.insurerAccountRef()).isEqualTo(INSURER_REF);
		assertThat(response.amount()).isEqualTo(10_000L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("농업 서버는 저장소 조회 전에 거절한다")
	void rejectsFarmService() {
		assertHttpStatus(() -> processor.process(ServiceCode.FARM, REQUEST), 403);

		verifyNoInteractions(customers, links, accounts, grants, transactions, entries, outboxService);
	}

	@Test
	@DisplayName("활성 보험 회원 연결이 없으면 출금하지 않는다")
	void rejectsMissingLink() {
		when(
			links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.empty());

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(customers, accounts, grants);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("사용자가 정지 또는 탈퇴 상태면 출금하지 않는다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		prepareCustomer();

		ReflectionTestUtils.setField(customer, "status", status);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts, grants);
	}

	@ParameterizedTest
	@ValueSource(strings = {"revokedAt", "serviceCode", "externalMemberId"})
	@DisplayName("회원 연결이 철회됐거나 서비스 또는 회원이 다르면 거절한다")
	void rejectsInvalidLink(String field) {
		prepareLink();

		Object value = switch (field) {
			case "revokedAt" -> TestFixtures.nowUtc();
			case "serviceCode" -> ServiceCode.FARM;
			case "externalMemberId" -> "99";
			default -> throw new IllegalArgumentException(field);
		};

		ReflectionTestUtils.setField(link, field, value);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts, grants);
	}

	@Test
	@DisplayName("다른 회원 연결에 발급된 동의는 계좌 조회 전에 거절한다")
	void rejectsGrantForDifferentLink() {
		prepareLink();
		stubPaymentTarget(999L);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("잠금 후 출금 계좌 소유자가 다르면 출금하지 않는다")
	void rechecksSourceOwnership() {
		prepareLockedAccounts();

		ReflectionTestUtils.setField(source, "customerId", 999L);

		assertRejectedWithoutWrites(403);

		verify(grants, never()).findForPaymentByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = "PREMIUM_PAYMENT", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("보험료 출금 목적이 아닌 동의는 사용할 수 없다")
	void rejectsDifferentGrantScope(Scope scope) {
		prepareLockedGrant();

		ReflectionTestUtils.setField(grant, "scope", scope);

		assertRejectedWithoutWrites(403);

		verify(customers, never()).findById(INSURER_ID);
	}

	@ParameterizedTest
	@ValueSource(strings = {"customerId", "linkId", "accountId", "serviceCode", "consentVersion", "expiresAt",
		"revokedAt", "grantedAt"})
	@DisplayName("동의 소유 관계·서비스·버전·유효기간이 맞지 않으면 출금하지 않는다")
	void rejectsInvalidGrant(String field) {
		prepareLockedGrant();

		Object value = switch (field) {
			case "customerId", "linkId", "accountId" -> 999L;
			case "serviceCode" -> ServiceCode.FARM;
			case "consentVersion" -> "v2";
			case "expiresAt", "revokedAt" -> TestFixtures.nowUtc();
			case "grantedAt" -> TestFixtures.nowUtc().plusSeconds(1);
			default -> throw new IllegalArgumentException(field);
		};

		ReflectionTestUtils.setField(grant, field, value);

		assertRejectedWithoutWrites(403);
	}

	@ParameterizedTest
	@ValueSource(booleans = {true, false})
	@DisplayName("출금 또는 보험사 입금 계좌 유형이 잘못되면 수납하지 않는다")
	void rejectsWrongAccountType(boolean changeSource) {
		prepareLockedGrant();

		if (changeSource) {
			ReflectionTestUtils.setField(source, "accountType", AccountType.INSURER_OPERATING);
		} else {
			ReflectionTestUtils.setField(destination, "accountType", AccountType.CUSTOMER);
		}

		assertRejectedWithoutWrites(changeSource ? 409 : 503);
	}

	@Test
	@DisplayName("출금 잔액이 부족하면 거래·원장·이벤트를 저장하지 않는다")
	void rejectsInsufficientBalance() {
		prepareEligibleResources();

		source.debit(15_000L);

		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(5_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);

		assertNoWrites();
	}

	@Test
	@DisplayName("보험사 계좌 잔액 한도를 초과하면 출금하지 않는다")
	void rejectsDestinationOverflow() {
		prepareEligibleResources();

		destination.credit(Long.MAX_VALUE - 200L);

		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(20_000L);
		assertThat(destination.getBalance()).isEqualTo(Long.MAX_VALUE);

		assertNoWrites();
	}

	@Test
	@DisplayName("거래 저장 대기 중 동의가 만료되면 출금·원장·이벤트 생성 전에 거절한다")
	void rechecksExpiryAfterTransactionInsert() {
		Instant initialTime = TestFixtures.CLOCK.instant();
		AtomicReference<Instant> time = new AtomicReference<>(initialTime);

		Clock controlledClock = mock(Clock.class);

		when(controlledClock.withZone(ZoneOffset.UTC)).thenReturn(controlledClock);
		when(controlledClock.getZone()).thenReturn(ZoneOffset.UTC);
		when(controlledClock.instant()).thenAnswer(invocation -> time.get());

		processor = processorWithClock(controlledClock);

		ReflectionTestUtils.setField(grant, "expiresAt", TestFixtures.nowUtc().plusSeconds(1));

		prepareEligibleResources();

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction saved = invocation.getArgument(0);

			ReflectionTestUtils.setField(saved, "id", 501L);
			time.set(initialTime.plusSeconds(2));

			return saved;
		});

		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), 403);

		assertThat(source.getBalance()).isEqualTo(20_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);

		verify(transactions, times(1)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("원장 저장 실패를 전달하고 이벤트 저장은 실행하지 않는다")
	void propagatesEntrySaveFailure() {
		prepareEligibleResources();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 원장 저장 실패");

		when(entries.saveAllAndFlush(any())).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(outboxService);
	}

	@Test
	@DisplayName("이벤트 저장 실패를 트랜잭션 호출부로 전달한다")
	void propagatesOutboxSaveFailure() {
		prepareEligibleResources();
		assignTransactionIdOnSave();

		IllegalStateException failure = new IllegalStateException("테스트용 이벤트 저장 실패");

		when(outboxService.recordSucceeded(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		InOrder order = inOrder(entries, outboxService);

		order.verify(entries).saveAllAndFlush(any());
		order.verify(outboxService).recordSucceeded(any(BankTransaction.class));
	}

	@Test
	@DisplayName("시도 번호 검증이 실패하면 고객·계좌 조회와 거래 저장을 하지 않는다")
	void stopsBeforeFinancialAccessWhenAttemptIsRejected() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "이미 차단된 출금 시도입니다.");

		doThrow(failure).when(controls).bindForPayment(REQUEST);

		assertThatThrownBy(() -> processor.process(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verify(controls).bindForPayment(REQUEST);

		verifyNoInteractions(customers, links, accounts, grants, transactions, entries, outboxService);

		assertThat(source.getBalance()).isEqualTo(20_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);
	}

	private PremiumPaymentProcessor processorWithClock(Clock clock) {
		return new PremiumPaymentProcessor(customers, links, accounts, grants, transactions, entries, outboxService,
			new InsurerAccountSettings(INSURER_REF), clock, "020", controls,
			mock(com.wonday.wonbankapi.honey.HoneyWalletRepository.class),
			mock(com.wonday.wonbankapi.honey.HoneyEntryRepository.class),
			new com.wonday.wonbankapi.honey.HoneySettlementSettings(""));
	}

	private void prepareCustomer() {
		VerificationTarget target = new VerificationTarget() {
			@Override
			public Long getId() {
				return LINK_ID;
			}

			@Override
			public Long getCustomerId() {
				return CUSTOMER_ID;
			}
		};

		when(
			links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.of(target));

		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
	}

	private void prepareLink() {
		prepareCustomer();

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(link));
	}

	private void stubPaymentTarget(Long linkId) {
		PaymentTarget target = new PaymentTarget() {
			@Override
			public Long getAccountId() {
				return source.getId();
			}

			@Override
			public Long getLinkId() {
				return linkId;
			}
		};

		when(grants.findPaymentTargetByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID)).thenReturn(Optional.of(target));
	}

	private void prepareLockedAccounts() {
		prepareLink();
		stubPaymentTarget(LINK_ID);

		TransferTarget target = () -> destination.getId();

		when(accounts.findTargetByAccountRef(INSURER_REF)).thenReturn(Optional.of(target));

		when(accounts.findForBalanceChangeById(source.getId())).thenReturn(Optional.of(source));

		when(accounts.findForBalanceChangeById(destination.getId())).thenReturn(Optional.of(destination));
	}

	private void prepareLockedGrant() {
		prepareLockedAccounts();

		when(grants.findForPaymentByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID)).thenReturn(Optional.of(grant));
	}

	private void prepareEligibleResources() {
		prepareLockedGrant();

		when(customers.findById(INSURER_ID)).thenReturn(Optional.of(insurer));
	}

	private void assignTransactionIdOnSave() {
		when(transactions.saveAndFlush(any(BankTransaction.class))).thenAnswer(invocation -> {
			BankTransaction saved = invocation.getArgument(0);

			if (saved.getId() == null) {
				assertThat(source.getBalance()).isEqualTo(20_000L);
				assertThat(destination.getBalance()).isEqualTo(200L);

				ReflectionTestUtils.setField(saved, "id", 501L);
			}

			return saved;
		});
	}

	private void assertRejectedWithoutWrites(int expectedStatus) {
		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), expectedStatus);

		assertThat(source.getBalance()).isEqualTo(20_000L);
		assertThat(destination.getBalance()).isEqualTo(200L);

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
}