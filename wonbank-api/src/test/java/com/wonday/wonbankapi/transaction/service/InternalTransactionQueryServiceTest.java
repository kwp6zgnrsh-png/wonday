package com.wonday.wonbankapi.transaction.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.dto.InternalTransactionResponse;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("서버 금융거래 결과 조회 서비스 단위 테스트")
class InternalTransactionQueryServiceTest {

	private static final Long SOURCE_ID = 101L;
	private static final Long DESTINATION_ID = 102L;

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	@Mock
	private BankTransactionRepository transactions;

	@Mock
	private BankAccountRepository accounts;

	private InternalTransactionQueryService service;

	@BeforeEach
	void setUp() {
		service = new InternalTransactionQueryService(transactions, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("호출 서비스·거래 유형·업무 참조값으로 조회하고 실제 계좌와 결과를 반환한다")
	void returnsTransactionForAuthorizedService(TransactionType type) {
		BankTransaction transaction = transaction(type);
		transaction.succeed(TestFixtures.nowUtc());

		stubTransaction(transaction);
		stubAccountReferences();

		InternalTransactionResponse response = query(type, authorizedService(type));

		assertThat(response.transactionRef()).isEqualTo(transaction.getTransactionRef());
		assertThat(response.transactionType()).isEqualTo(type);
		assertThat(response.businessReference()).isEqualTo(businessReference(type));
		assertThat(response.sourceAccountRef()).isEqualTo(SOURCE_REF);
		assertThat(response.destinationAccountRef()).isEqualTo(DESTINATION_REF);
		assertThat(response.amount()).isEqualTo(10_000L);
		assertThat(response.currency()).isEqualTo("KRW");
		assertThat(response.status()).isEqualTo(Status.SUCCEEDED);
		assertThat(response.failureCode()).isNull();

		assertThat(response.requestedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(response.requestedAt().toInstant()).isEqualTo(
			transaction.getRequestedAt().toInstant(ZoneOffset.UTC));
		assertThat(response.completedAt().toInstant()).isEqualTo(
			transaction.getCompletedAt().toInstant(ZoneOffset.UTC));

		verify(transactions).findByClientServiceAndTransactionTypeAndBusinessReference(clientService(type), type,
			businessReference(type));

		verify(accounts).findByIdIn(List.of(SOURCE_ID, DESTINATION_ID));

		// 조회 외의 저장·잠금 등 추가 작업이 없어야 한다.
		verifyNoMoreInteractions(transactions, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("다른 서버의 거래 종류는 저장소 조회 전에 403으로 거절한다")
	void rejectsWrongService(TransactionType type) {
		ServiceCode wrongService = type == TransactionType.SALARY ? ServiceCode.INSURANCE : ServiceCode.FARM;

		assertHttpStatus(() -> query(type, wrongService), 403);

		verifyNoInteractions(transactions, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("호출 서비스가 없으면 저장소 조회 전에 401로 거절한다")
	void rejectsMissingService(TransactionType type) {
		assertHttpStatus(() -> query(type, null), 401);

		verifyNoInteractions(transactions, accounts);
	}

	@ParameterizedTest
	@MethodSource("invalidBusinessIds")
	@DisplayName("업무 ID나 납부 회차가 양수가 아니면 400으로 거절한다")
	void rejectsInvalidBusinessIds(TransactionType type, long businessId, long installmentNumber) {
		assertHttpStatus(() -> query(type, authorizedService(type), businessId, installmentNumber), 400);

		verifyNoInteractions(transactions, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("조회 가능한 거래가 없으면 계좌 조회 없이 404를 반환한다")
	void returnsNotFoundWithoutAccountQuery(TransactionType type) {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(clientService(type), type,
			businessReference(type))).thenReturn(Optional.empty());

		assertHttpStatus(() -> query(type, authorizedService(type)), 404);

		verifyNoInteractions(accounts);
	}

	@ParameterizedTest
	@EnumSource(Status.class)
	@DisplayName("저장된 거래 상태와 실패 코드 및 완료 시각을 그대로 반환한다")
	void preservesStoredStatus(Status status) {
		BankTransaction transaction = transaction(TransactionType.PREMIUM);

		switch (status) {
			case REQUESTED -> {
				// 생성 직후 상태를 유지한다.
			}
			case PROCESSING -> transaction.markProcessing();
			case SUCCEEDED -> transaction.succeed(TestFixtures.nowUtc());
			case FAILED -> transaction.fail("TEST_FAILURE", TestFixtures.nowUtc());
		}

		stubTransaction(transaction);
		stubAccountReferences();

		InternalTransactionResponse response = service.findPremiumPayment(ServiceCode.INSURANCE, 123L, 1L);

		assertThat(response.status()).isEqualTo(status);

		if (status == Status.FAILED) {
			assertThat(response.failureCode()).isEqualTo("TEST_FAILURE");
		} else {
			assertThat(response.failureCode()).isNull();
		}

		if (status == Status.REQUESTED || status == Status.PROCESSING) {
			assertThat(response.completedAt()).isNull();
		} else {
			assertThat(response.completedAt()).isNotNull();
			assertThat(response.completedAt().toInstant()).isEqualTo(
				transaction.getCompletedAt().toInstant(ZoneOffset.UTC));
		}
	}

	@Test
	@DisplayName("DB 조회 장애를 거래 없음으로 바꾸지 않고 전달한다")
	void propagatesDatabaseFailure() {
		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("테스트용 DB 조회 실패");

		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.INSURANCE,
			TransactionType.PREMIUM, "premium:123:1")).thenThrow(failure);

		assertThatThrownBy(() -> service.findPremiumPayment(ServiceCode.INSURANCE, 123L, 1L)).isSameAs(failure);

		verifyNoInteractions(accounts);
	}

	private InternalTransactionResponse query(TransactionType type, ServiceCode serviceCode) {
		long businessId = switch (type) {
			case PREMIUM -> 123L;
			case CLAIM_PAYOUT -> 456L;
			case SALARY -> 789L;
			default -> throw new IllegalArgumentException(type.name());
		};

		return query(type, serviceCode, businessId, 1L);
	}

	private InternalTransactionResponse query(TransactionType type, ServiceCode serviceCode, long businessId,
		long installmentNumber) {
		return switch (type) {
			case PREMIUM -> service.findPremiumPayment(serviceCode, businessId, installmentNumber);
			case CLAIM_PAYOUT -> service.findClaimPayout(serviceCode, businessId);
			case SALARY -> service.findSalaryPayment(serviceCode, businessId);
			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private BankTransaction transaction(TransactionType type) {
		return switch (type) {
			case PREMIUM ->
				BankTransaction.requestPremiumPayment(123L, 1L, SOURCE_ID, DESTINATION_ID, 301L, 10_000L, "보험료 납부 고객",
					TestFixtures.nowUtc().minusMinutes(1));
			case CLAIM_PAYOUT ->
				BankTransaction.requestClaimPayout(456L, SOURCE_ID, DESTINATION_ID, 302L, 10_000L, "테스트 보험사",
					TestFixtures.nowUtc().minusMinutes(1));
			case SALARY ->
				BankTransaction.requestSalaryPayment(789L, SOURCE_ID, DESTINATION_ID, 301L, 302L, 10_000L, "급여 지급 고객",
					TestFixtures.nowUtc().minusMinutes(1));
			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private void stubTransaction(BankTransaction transaction) {
		when(transactions.findByClientServiceAndTransactionTypeAndBusinessReference(transaction.getClientService(),
			transaction.getTransactionType(), transaction.getBusinessReference())).thenReturn(Optional.of(transaction));
	}

	private void stubAccountReferences() {
		AccountRefView source = mock(AccountRefView.class);
		when(source.getId()).thenReturn(SOURCE_ID);
		when(source.getAccountRef()).thenReturn(SOURCE_REF);

		AccountRefView destination = mock(AccountRefView.class);
		when(destination.getId()).thenReturn(DESTINATION_ID);
		when(destination.getAccountRef()).thenReturn(DESTINATION_REF);

		// DB 반환 순서와 관계없이 ID로 올바르게 연결해야 한다.
		when(accounts.findByIdIn(List.of(SOURCE_ID, DESTINATION_ID))).thenReturn(List.of(destination, source));
	}

	private ClientService clientService(TransactionType type) {
		return type == TransactionType.SALARY ? ClientService.FARM : ClientService.INSURANCE;
	}

	private ServiceCode authorizedService(TransactionType type) {
		return type == TransactionType.SALARY ? ServiceCode.FARM : ServiceCode.INSURANCE;
	}

	private String businessReference(TransactionType type) {
		return switch (type) {
			case PREMIUM -> "premium:123:1";
			case CLAIM_PAYOUT -> "claim-payout:456";
			case SALARY -> "salary:789";
			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	private static Stream<Arguments> invalidBusinessIds() {
		return Stream.of(Arguments.of(TransactionType.PREMIUM, 0L, 1L), Arguments.of(TransactionType.PREMIUM, -1L, 1L),
			Arguments.of(TransactionType.PREMIUM, 123L, 0L), Arguments.of(TransactionType.PREMIUM, 123L, -1L),
			Arguments.of(TransactionType.CLAIM_PAYOUT, 0L, 1L), Arguments.of(TransactionType.CLAIM_PAYOUT, -1L, 1L),
			Arguments.of(TransactionType.SALARY, 0L, 1L), Arguments.of(TransactionType.SALARY, -1L, 1L));
	}
}