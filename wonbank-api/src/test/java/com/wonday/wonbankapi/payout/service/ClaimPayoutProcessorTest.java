package com.wonday.wonbankapi.payout.service;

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
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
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
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResponse;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험금 지급 처리 서비스 단위 테스트")
class ClaimPayoutProcessorTest {

	private static final Long CUSTOMER_ID = 1L;
	private static final Long INSURER_ID = 2L;
	private static final Long LINK_ID = 10L;
	private static final Long GRANT_ID = 30L;

	private static final String GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final ClaimPayoutRequest REQUEST = new ClaimPayoutRequest(456L, "42", GRANT_REF, 100_000L);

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

	@Mock
	private ClaimPayoutControlService controlService;

	@Captor
	private ArgumentCaptor<Iterable<BankEntry>> entryCaptor;

	private ClaimPayoutProcessor processor;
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

		AccountNumberCrypto crypto = TestFixtures.crypto();
		String insurerNumber = "1005123456789";

		source = BankAccount.openInsurerOperatingAccount(insurer, "020", crypto.encrypt("020", insurerNumber),
			crypto.fingerprint("020", insurerNumber), "6789", TestFixtures.nowUtc());

		ReflectionTestUtils.setField(source, "id", 101L);
		ReflectionTestUtils.setField(source, "accountRef", INSURER_REF);
		source.credit(250_000L);

		destination = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(destination, "id", 102L);
		destination.credit(50_000L);

		grant = new AccountAccessGrant(LINK_ID, CUSTOMER_ID, ServiceCode.INSURANCE, destination.getId(),
			Scope.PAYOUT_RECEIVE, "v1", TestFixtures.nowUtc().minusDays(1), null);

		ReflectionTestUtils.setField(grant, "id", GRANT_ID);
		ReflectionTestUtils.setField(grant, "grantRef", GRANT_REF);
	}

	@ParameterizedTest
	@ValueSource(longs = {101L, 103L})
	@DisplayName("잠금 순서를 지키고 보험금 거래·원장·outbox를 순서대로 저장한다")
	void paysWithConsistentLockOrder(long sourceId) {
		ReflectionTestUtils.setField(source, "id", sourceId);

		prepareEligibleResources();
		assignTransactionIdOnSave();

		ClaimPayoutResponse response = processor.process(ServiceCode.INSURANCE, REQUEST);

		assertThat(source.getBalance()).isEqualTo(150_000L);
		assertThat(destination.getBalance()).isEqualTo(150_000L);
		assertThat(source.getBalance() + destination.getBalance()).isEqualTo(300_000L);

		InOrder lockOrder = inOrder(customers, links, accounts, grants);

		lockOrder.verify(customers).findForAccountGrantById(CUSTOMER_ID);
		lockOrder.verify(links).findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID);
		lockOrder.verify(accounts).findForBalanceChangeById(Math.min(sourceId, destination.getId()));
		lockOrder.verify(accounts).findForBalanceChangeById(Math.max(sourceId, destination.getId()));
		lockOrder.verify(grants).findForPaymentByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID);

		ArgumentCaptor<BankTransaction> transactionCaptor = ArgumentCaptor.forClass(BankTransaction.class);

		verify(transactions, times(2)).saveAndFlush(transactionCaptor.capture());

		BankTransaction saved = transactionCaptor.getValue();

		assertThat(saved.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(saved.getTransactionType()).isEqualTo(TransactionType.CLAIM_PAYOUT);
		assertThat(saved.getBusinessReference()).isEqualTo("claim-payout:456");
		assertThat(saved.getSourceAccountId()).isEqualTo(sourceId);
		assertThat(saved.getDestinationAccountId()).isEqualTo(destination.getId());

		// 보험사 출금이므로 사용자 출금 동의는 사용하지 않는다.
		assertThat(saved.getDebitGrantId()).isNull();
		assertThat(saved.getCreditGrantId()).isEqualTo(GRANT_ID);

		assertThat(saved.getAmount()).isEqualTo(100_000L);
		assertThat(saved.getDepositorName()).isEqualTo(insurer.getName());

		verify(entries).saveAllAndFlush(entryCaptor.capture());

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAmountSigned).containsExactly(-100_000L, 100_000L);

		assertThat(entryCaptor.getValue()).extracting(BankEntry::getAccountId)
			.containsExactly(sourceId, destination.getId());

		InOrder writeOrder = inOrder(transactions, entries, outboxService);

		writeOrder.verify(transactions, times(2)).saveAndFlush(same(saved));
		writeOrder.verify(entries).saveAllAndFlush(any());
		writeOrder.verify(outboxService).recordSucceeded(same(saved));

		assertThat(response.payoutId()).isEqualTo(456L);
		assertThat(response.transactionRef()).isEqualTo(saved.getTransactionRef());
		assertThat(response.insurerAccountRef()).isEqualTo(INSURER_REF);
		assertThat(response.destinationAccountRef()).isEqualTo(destination.getAccountRef());
		assertThat(response.amount()).isEqualTo(100_000L);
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
	@DisplayName("활성 보험 회원 연결이 없으면 지급하지 않는다")
	void rejectsMissingLink() {
		when(
			links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.empty());

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(customers, accounts, grants);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("수령 고객이 정지 또는 탈퇴 상태면 지급하지 않는다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		prepareCustomer();

		ReflectionTestUtils.setField(customer, "status", status);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts, grants);
	}

	@ParameterizedTest
	@ValueSource(strings = {"revokedAt", "serviceCode", "externalMemberId"})
	@DisplayName("연결이 철회됐거나 서비스 또는 회원이 다르면 지급하지 않는다")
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
	@DisplayName("다른 회원 연결의 수령 동의는 계좌 조회 전에 거절한다")
	void rejectsGrantForDifferentLink() {
		prepareLink();
		stubPaymentTarget(999L);

		assertRejectedWithoutWrites(403);

		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("잠금 후 입금 계좌 소유자가 다르면 지급하지 않는다")
	void rechecksDestinationOwnership() {
		prepareLockedAccounts();

		ReflectionTestUtils.setField(destination, "customerId", 999L);

		assertRejectedWithoutWrites(403);

		verify(grants, never()).findForPaymentByGrantRefAndCustomerId(GRANT_REF, CUSTOMER_ID);
	}

	@ParameterizedTest
	@EnumSource(value = Scope.class, names = "PAYOUT_RECEIVE", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("보험금 수령 목적이 아닌 동의는 사용할 수 없다")
	void rejectsDifferentGrantScope(Scope scope) {
		prepareLockedGrant();

		ReflectionTestUtils.setField(grant, "scope", scope);

		assertRejectedWithoutWrites(403);
	}

	@ParameterizedTest
	@ValueSource(strings = {"customerId", "linkId", "accountId", "serviceCode", "consentVersion", "expiresAt",
		"revokedAt", "grantedAt"})
	@DisplayName("동의 소유 관계·서비스·버전·유효기간이 맞지 않으면 거절한다")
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
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("보험사 출금 계좌가 비활성이면 지급하지 않는다")
	void rejectsInactiveInsurerAccount(AccountStatus status) {
		prepareLockedGrant();

		ReflectionTestUtils.setField(source, "status", status);

		assertRejectedWithoutWrites(503);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("사용자 입금 계좌가 비활성이면 지급하지 않는다")
	void rejectsInactiveDestination(AccountStatus status) {
		prepareEligibleResources();

		ReflectionTestUtils.setField(destination, "status", status);

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("보험사 공용 계좌가 아닌 계좌에서는 출금할 수 없다")
	void rejectsWrongSourceAccountType() {
		prepareLockedGrant();

		ReflectionTestUtils.setField(source, "accountType", AccountType.CUSTOMER);

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("개인용 계좌가 아닌 계좌에는 보험금을 입금할 수 없다")
	void rejectsWrongDestinationAccountType() {
		prepareEligibleResources();

		ReflectionTestUtils.setField(destination, "accountType", AccountType.INSURER_OPERATING);

		assertRejectedWithoutWrites(409);
	}

	@Test
	@DisplayName("보험사 고객이 활성 법인이 아니면 지급하지 않는다")
	void rejectsNonCorporateInsurer() {
		prepareEligibleResources();

		ReflectionTestUtils.setField(insurer, "customerType", CustomerType.INDIVIDUAL);

		assertRejectedWithoutWrites(503);
	}

	@Test
	@DisplayName("보험사 잔액이 부족하면 사용자 잔액을 늘리지 않는다")
	void rejectsInsufficientInsurerBalance() {
		prepareEligibleResources();

		source.debit(200_000L);

		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(50_000L);
		assertThat(destination.getBalance()).isEqualTo(50_000L);

		assertNoWrites();
	}

	@Test
	@DisplayName("사용자 입금 한도를 초과하면 보험사 계좌에서 출금하지 않는다")
	void rejectsDestinationOverflow() {
		prepareEligibleResources();

		destination.credit(Long.MAX_VALUE - 50_000L);

		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), 409);

		assertThat(source.getBalance()).isEqualTo(250_000L);
		assertThat(destination.getBalance()).isEqualTo(Long.MAX_VALUE);

		assertNoWrites();
	}

	@Test
	@DisplayName("저장 대기 중 동의가 만료되면 지급·원장·이벤트 생성 전에 거절한다")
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

		assertThat(source.getBalance()).isEqualTo(250_000L);
		assertThat(destination.getBalance()).isEqualTo(50_000L);

		verify(transactions, times(1)).saveAndFlush(any(BankTransaction.class));

		verifyNoInteractions(entries, outboxService);
	}

	@Test
	@DisplayName("거래 최초 저장 실패 시 잔액·원장·이벤트를 변경하지 않는다")
	void transactionInsertFailureDoesNotChangeBalances() {
		prepareEligibleResources();

		IllegalStateException failure = new IllegalStateException("테스트용 거래 저장 실패");

		when(transactions.saveAndFlush(any(BankTransaction.class))).thenThrow(failure);

		assertThatThrownBy(() -> processor.process(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		assertThat(source.getBalance()).isEqualTo(250_000L);
		assertThat(destination.getBalance()).isEqualTo(50_000L);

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

	private ClaimPayoutProcessor processorWithClock(Clock clock) {
		return new ClaimPayoutProcessor(customers, links, accounts, grants, transactions, entries, outboxService,
			new InsurerAccountSettings(INSURER_REF), clock, "020", controlService);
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
				return destination.getId();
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

		TransferTarget target = () -> source.getId();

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
				assertThat(source.getBalance()).isEqualTo(250_000L);
				assertThat(destination.getBalance()).isEqualTo(50_000L);

				ReflectionTestUtils.setField(saved, "id", 501L);
			}

			return saved;
		});
	}

	private void assertRejectedWithoutWrites(int expectedStatus) {
		assertHttpStatus(() -> processor.process(ServiceCode.INSURANCE, REQUEST), expectedStatus);

		assertThat(source.getBalance()).isEqualTo(250_000L);
		assertThat(destination.getBalance()).isEqualTo(50_000L);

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