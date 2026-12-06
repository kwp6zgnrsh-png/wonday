package com.wonday.wonbankapi.premium.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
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
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResolutionResponse;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResolutionResponse.Status;
import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 이전 출금 시도 정리 서비스 단위 테스트")
class PremiumPaymentResolutionServiceTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String OLD_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String NEW_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String SOURCE_REF = "55555555-5555-4555-8555-555555555555";

	private static final String INSURER_REF = "66666666-6666-4666-8666-666666666666";

	private static final PremiumPaymentRequest REQUEST = new PremiumPaymentRequest(42L, 1L, "7", OLD_GRANT, 11_600L,
		1L);

	@Mock
	private PremiumPaymentControlService controlService;

	@Mock
	private PremiumPaymentControlRepository controls;

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private AccountAccessGrantRepository grants;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private EntityManager entityManager;

	private PremiumPaymentResolutionService service;

	@BeforeEach
	void setUp() {
		Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));

		service = new PremiumPaymentResolutionService(controlService, controls, transactions, accounts, grants, links,
			entityManager, clock);
	}

	@Test
	@DisplayName("제어 행 잠금 후 거래가 없으면 이전 시도를 차단하고 다음 번호를 반환한다")
	void blocksUnpaidAttemptAfterCheckingTransaction() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW);

		givenControl(control);
		givenNoTransaction();

		PremiumPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(result.attemptNumber()).isEqualTo(1L);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);
		assertThat(result.payment()).isNull();

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();

		InOrder order = inOrder(controlService, transactions, controls);

		order.verify(controlService).lock(REQUEST);
		order.verify(transactions)
			.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.INSURANCE, TransactionType.PREMIUM,
				"premium:42:1");
		order.verify(controls).flush();

		verifyNoInteractions(accounts, grants, links, entityManager);
	}

	@Test
	@DisplayName("아직 도착하지 않은 이전 요청도 거래가 없으면 차단할 수 있다")
	void blocksAttemptBeforePaymentRequestArrives() {
		PremiumPaymentControl control = control();

		givenControl(control);
		givenNoTransaction();

		PremiumPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(control.getAttemptNumber()).isEqualTo(2L);

		assertThatThrownBy(() -> control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("정리 요청을 반복해도 다음 시도에 연결한 새 동의를 지우지 않는다")
	void repeatedResolutionPreservesNewGrant() {
		PremiumPaymentControl control = control();

		control.blockAttemptAndAdvance(1L, "7", 11_600L, OLD_GRANT, NOW);
		control.bindAttempt(2L, "7", 11_600L, NEW_GRANT, NOW);

		givenControl(control);
		givenNoTransaction();

		PremiumPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.RETRY_ALLOWED);
		assertThat(result.nextAttemptNumber()).isEqualTo(2L);

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);
	}

	@Test
	@DisplayName("이미 성공한 거래가 있으면 다음 시도를 허용하지 않고 기존 결과를 반환한다")
	void returnsExistingSuccessfulPayment() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW);

		BankTransaction transaction = transaction(11_600L);
		transaction.succeed(NOW);

		givenControl(control);
		givenTransaction(transaction);
		givenHistoricalIdentity("7", false);
		givenAccountReferences();

		PremiumPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.PAID);
		assertThat(result.nextAttemptNumber()).isNull();
		assertThat(result.payment()).isNotNull();

		assertThat(result.payment().transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(result.payment().sourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(result.payment().insurerAccountRef()).isEqualTo(INSURER_REF);
		assertThat(result.payment().amount()).isEqualTo(11_600L);
		assertThat(result.payment().completedAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);

		verify(entityManager).refresh(transaction);
		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("동의와 회원 연결을 철회했어도 과거 성공 거래는 회수할 수 있다")
	void returnsSuccessAfterGrantAndLinkRevocation() {
		PremiumPaymentControl control = control();
		BankTransaction transaction = transaction(11_600L);

		transaction.succeed(NOW);

		givenControl(control);
		givenTransaction(transaction);
		givenHistoricalIdentity("7", true);
		givenAccountReferences();

		PremiumPaymentResolutionResponse result = resolve();

		assertThat(result.status()).isEqualTo(Status.PAID);
		assertThat(result.payment().transactionRef()).isEqualTo(transaction.getTransactionRef());

		assertThat(control.getAttemptNumber()).isEqualTo(1L);

		verify(controls, never()).flush();
	}

	@ParameterizedTest
	@EnumSource(value = BankTransaction.Status.class, names = {"REQUESTED", "PROCESSING", "FAILED"})
	@DisplayName("성공 이외의 기존 거래가 있으면 다음 시도를 허용하지 않는다")
	void rejectsExistingNonSucceededTransaction(BankTransaction.Status status) {
		PremiumPaymentControl control = control();
		BankTransaction transaction = transaction(11_600L);

		ReflectionTestUtils.setField(transaction, "status", status);

		givenControl(control);
		givenTransaction(transaction);

		assertConflict(this::resolve);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);

		verify(controls, never()).flush();
		verifyNoInteractions(grants, links, accounts);
	}

	@Test
	@DisplayName("기존 성공 거래의 금액이 다르면 완료 처리와 다음 시도 허용을 모두 거절한다")
	void rejectsSuccessfulTransactionWithDifferentAmount() {
		PremiumPaymentControl control = control();
		BankTransaction transaction = transaction(12_000L);

		transaction.succeed(NOW);

		givenControl(control);
		givenTransaction(transaction);

		assertConflict(this::resolve);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);

		verify(controls, never()).flush();
		verifyNoInteractions(grants, links, accounts);
	}

	@Test
	@DisplayName("기존 성공 거래의 회원이 다르면 결과를 반환하지 않는다")
	void rejectsSuccessfulTransactionWithDifferentMember() {
		PremiumPaymentControl control = control();
		BankTransaction transaction = transaction(11_600L);

		transaction.succeed(NOW);

		givenControl(control);
		givenTransaction(transaction);
		givenHistoricalIdentity("8", false);

		assertConflict(this::resolve);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);

		verify(controls, never()).flush();
		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("현재 시도와 다른 동의로 정리하려 하면 번호를 증가시키지 않는다")
	void rejectsWrongGrantForCurrentAttempt() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, NEW_GRANT, NOW);

		givenControl(control);
		givenNoTransaction();

		assertConflict(this::resolve);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("아직 허용하지 않은 미래 시도의 정리는 거래 조회 전에 거절한다")
	void rejectsFutureAttemptBeforeTransactionQuery() {
		PremiumPaymentControl control = control();

		PremiumPaymentRequest future = new PremiumPaymentRequest(42L, 1L, "7", NEW_GRANT, 11_600L, 2L);

		when(controlService.lock(future)).thenReturn(control);

		assertConflict(() -> service.resolve(ServiceCode.INSURANCE, future));

		verifyNoInteractions(transactions, controls, grants, links, accounts);
	}

	@Test
	@DisplayName("이미 더 새로운 시도로 진행했으면 오래된 정리 응답을 새로 발급하지 않는다")
	void rejectsStaleResolutionForMuchOlderAttempt() {
		PremiumPaymentControl control = control();

		control.blockAttemptAndAdvance(1L, "7", 11_600L, OLD_GRANT, NOW);
		control.bindAttempt(2L, "7", 11_600L, NEW_GRANT, NOW);
		control.blockAttemptAndAdvance(2L, "7", 11_600L, NEW_GRANT, NOW);

		givenControl(control);
		givenNoTransaction();

		assertConflict(this::resolve);

		assertThat(control.getAttemptNumber()).isEqualTo(3L);

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("보험 이외의 서버는 제어 행을 조회하기 전에 거절한다")
	void rejectsFarmService() {
		assertThatThrownBy(() -> service.resolve(ServiceCode.FARM, REQUEST)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(403));

		verifyNoInteractions(controlService, controls, transactions, accounts, grants, links, entityManager);
	}

	@Test
	@DisplayName("제어 행 잠금 실패는 정상적인 재시도 허용으로 바꾸지 않는다")
	void propagatesControlLockFailure() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "합성 제어 행 잠금 실패");

		when(controlService.lock(REQUEST)).thenThrow(failure);

		assertThatThrownBy(this::resolve).isSameAs(failure);

		verifyNoInteractions(controls, transactions, accounts, grants, links, entityManager);
	}

	private PremiumPaymentResolutionResponse resolve() {
		return service.resolve(ServiceCode.INSURANCE, REQUEST);
	}

	private PremiumPaymentControl control() {
		return PremiumPaymentControl.create(42L, 1L, "7", 11_600L, NOW);
	}

	private BankTransaction transaction(long amount) {
		return BankTransaction.requestPremiumPayment(42L, 1L, 101L, 102L, 30L, amount, "테스트 입금자", NOW.minusSeconds(1));
	}

	private void givenControl(PremiumPaymentControl control) {
		when(controlService.lock(REQUEST)).thenReturn(control);
	}

	private void givenNoTransaction() {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.INSURANCE,
			TransactionType.PREMIUM, "premium:42:1")).thenReturn(Optional.empty());
	}

	private void givenTransaction(BankTransaction transaction) {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.INSURANCE,
			TransactionType.PREMIUM, "premium:42:1")).thenReturn(Optional.of(transaction));
	}

	private void givenHistoricalIdentity(String externalMemberId, boolean revoked) {
		AccountAccessGrant grant = new AccountAccessGrant(10L, 1L, ServiceCode.INSURANCE, 101L, Scope.PREMIUM_PAYMENT,
			"v1", NOW.minusDays(1), null);

		ExternalMemberLink link = new ExternalMemberLink(1L, ServiceCode.INSURANCE, externalMemberId, NOW.minusDays(1));

		if (revoked) {
			grant.revoke(NOW);
			link.revoke(NOW);
		}

		when(grants.findById(30L)).thenReturn(Optional.of(grant));
		when(links.findById(10L)).thenReturn(Optional.of(link));
	}

	private void givenAccountReferences() {
		AccountRefView source = accountRef(101L, SOURCE_REF);
		AccountRefView destination = accountRef(102L, INSURER_REF);

		when(accounts.findByIdIn(List.of(101L, 102L))).thenReturn(List.of(source, destination));
	}

	private AccountRefView accountRef(Long id, String ref) {
		AccountRefView view = mock(AccountRefView.class);

		when(view.getId()).thenReturn(id);
		when(view.getAccountRef()).thenReturn(ref);

		return view;
	}

	private void assertConflict(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));
	}
}