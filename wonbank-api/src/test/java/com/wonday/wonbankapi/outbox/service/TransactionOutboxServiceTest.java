package com.wonday.wonbankapi.outbox.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("거래 성공 outbox 저장 서비스 단위 테스트")
class TransactionOutboxServiceTest {

	private static final Long TRANSACTION_ID = 501L;
	private static final Long SOURCE_ID = 101L;
	private static final Long DESTINATION_ID = 102L;

	private static final String SOURCE_REF =
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_REF =
		"bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String BUSINESS_UUID =
		"33333333-4444-4555-8666-777777777777";

	@Mock
	private OutboxEventRepository events;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private ObjectMapper objectMapper;

	private final ObjectMapper jsonMapper =
		JsonMapper.builder().build();

	private TransactionOutboxService service;

	@BeforeEach
	void setUp() {
		service = new TransactionOutboxService(
			events,
			accounts,
			objectMapper
		);
	}

	@ParameterizedTest
	@EnumSource(
		value = TransactionType.class,
		names = {
			"TRANSFER",
			"SALARY",
			"PREMIUM",
			"CLAIM_PAYOUT",
			"ONE_WON_VERIFICATION",
			"MOCK_FUNDING"
		}
	)
	@DisplayName("각 성공 거래의 계좌·금액·시각을 고정한 대기 이벤트를 저장한다")
	void recordsSucceededTransaction(TransactionType type) {
		BankTransaction transaction = succeeded(type);

		stubMissingEvent();
		stubAccountReferences(transaction);
		useRealSerialization();

		when(events.saveAndFlush(any(OutboxEvent.class)))
			.thenAnswer(invocation -> invocation.getArgument(0));

		OutboxEvent saved = service.recordSucceeded(transaction);

		assertThat(saved.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(saved.getEventType())
			.isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(saved.getStatus())
			.isEqualTo(OutboxEvent.Status.PENDING);
		assertThat(saved.getAttemptCount()).isZero();
		assertThat(saved.getLockToken()).isNull();
		assertThat(saved.getLockedUntil()).isNull();
		assertThat(saved.getLastErrorCode()).isNull();
		assertThat(saved.getPublishedAt()).isNull();

		assertThat(saved.getOccurredAt())
			.isEqualTo(transaction.getCompletedAt());
		assertThat(saved.getNextAttemptAt())
			.isEqualTo(transaction.getCompletedAt());

		assertThat(UUID.fromString(saved.getEventRef()).toString())
			.isEqualTo(saved.getEventRef());

		JsonNode body = jsonMapper.readTree(saved.getPayload());

		assertThat(body.path("schemaVersion").asInt()).isEqualTo(1);
		assertThat(body.path("eventRef").asText())
			.isEqualTo(saved.getEventRef());
		assertThat(body.path("eventType").asText())
			.isEqualTo(OutboxEvent.TRANSACTION_SUCCEEDED);
		assertThat(body.path("clientService").asText())
			.isEqualTo(expectedClient(type).name());
		assertThat(body.path("transactionRef").asText())
			.isEqualTo(transaction.getTransactionRef());
		assertThat(body.path("transactionType").asText())
			.isEqualTo(type.name());
		assertThat(body.path("businessReference").asText())
			.isEqualTo(transaction.getBusinessReference());
		assertThat(body.path("amount").asLong())
			.isEqualTo(transaction.getAmount());
		assertThat(body.path("currency").asText()).isEqualTo("KRW");
		assertThat(body.path("status").asText()).isEqualTo("SUCCEEDED");

		assertThat(body.path("destinationAccountRef").asText())
			.isEqualTo(DESTINATION_REF);

		if (type == TransactionType.MOCK_FUNDING) {
			assertThat(body.has("sourceAccountRef")).isTrue();
			assertThat(body.path("sourceAccountRef").isNull()).isTrue();

			verify(accounts).findByIdIn(
				List.of(DESTINATION_ID)
			);
		} else {
			assertThat(body.path("sourceAccountRef").asText())
				.isEqualTo(SOURCE_REF);

			verify(accounts).findByIdIn(
				List.of(SOURCE_ID, DESTINATION_ID)
			);
		}

		// DTO 재역직렬화에 따른 시간대 보정을 피하고 원문을 검사한다.
		OffsetDateTime occurredAt = OffsetDateTime.parse(
			body.path("occurredAt").asText()
		);
		OffsetDateTime completedAt = OffsetDateTime.parse(
			body.path("completedAt").asText()
		);

		assertThat(occurredAt).isEqualTo(completedAt);
		assertThat(completedAt.getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));
		assertThat(completedAt.toInstant()).isEqualTo(
			transaction.getCompletedAt().toInstant(ZoneOffset.UTC)
		);

		assertThat(saved.getPayload()).doesNotContain(
			"depositorName",
			"destinationAccountNumber",
			"identityNumber"
		);

		verify(events).saveAndFlush(same(saved));
		verify(objectMapper)
			.writeValueAsString(any(TransactionSucceededEvent.class));
	}

	@Test
	@DisplayName("이미 저장된 이벤트는 본문을 재생성하지 않고 그대로 반환한다")
	void reusesExistingEvent() {
		BankTransaction transaction =
			succeeded(TransactionType.TRANSFER);

		OutboxEvent existing = OutboxEvent.pending(
			transaction,
			"44444444-5555-4666-8777-888888888888",
			"{\"stored\":true}"
		);

		ReflectionTestUtils.setField(
			existing,
			"status",
			OutboxEvent.Status.PUBLISHED
		);
		ReflectionTestUtils.setField(
			existing,
			"publishedAt",
			TestFixtures.nowUtc()
		);

		when(events.findByTransactionIdAndEventType(
			TRANSACTION_ID,
			OutboxEvent.TRANSACTION_SUCCEEDED
		)).thenReturn(Optional.of(existing));

		OutboxEvent result = service.recordSucceeded(transaction);

		assertThat(result).isSameAs(existing);
		assertThat(result.getPayload()).isEqualTo("{\"stored\":true}");

		verifyNoInteractions(accounts, objectMapper);
		verify(events, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("거래가 없으면 저장소 호출 전에 거절한다")
	void rejectsNullTransaction() {
		assertThatNullPointerException()
			.isThrownBy(() -> service.recordSucceeded(null))
			.withMessage("이벤트를 생성할 거래가 필요합니다.");

		verifyNoInteractions(events, accounts, objectMapper);
	}

	@Test
	@DisplayName("저장되지 않은 성공 거래에는 이벤트를 생성하지 않는다")
	void rejectsUnsavedTransaction() {
		BankTransaction transaction =
			requested(TransactionType.TRANSFER);

		transaction.succeed(TestFixtures.nowUtc());

		assertThatIllegalArgumentException()
			.isThrownBy(() -> service.recordSucceeded(transaction))
			.withMessage("저장된 거래만 이벤트를 생성할 수 있습니다.");

		verifyNoInteractions(events, accounts, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(
		value = Status.class,
		names = "SUCCEEDED",
		mode = EnumSource.Mode.EXCLUDE
	)
	@DisplayName("성공하지 않은 거래에는 완료 이벤트를 생성하지 않는다")
	void rejectsUnsuccessfulTransaction(Status status) {
		BankTransaction transaction =
			requested(TransactionType.TRANSFER);

		ReflectionTestUtils.setField(
			transaction,
			"id",
			TRANSACTION_ID
		);

		switch (status) {
			case REQUESTED -> {
				// 생성 직후 상태를 유지한다.
			}
			case PROCESSING -> transaction.markProcessing();
			case FAILED -> transaction.fail(
				"TEST_FAILURE",
				TestFixtures.nowUtc()
			);
			default -> throw new IllegalArgumentException(status.name());
		}

		assertThatIllegalArgumentException()
			.isThrownBy(() -> service.recordSucceeded(transaction))
			.withMessage("성공한 거래만 완료 이벤트를 생성할 수 있습니다.");

		verifyNoInteractions(events, accounts, objectMapper);
	}

	@ParameterizedTest
	@ValueSource(longs = {101L, 102L})
	@DisplayName("거래 계좌의 참조값을 찾지 못하면 이벤트를 저장하지 않는다")
	void rejectsMissingAccountReference(long missingAccountId) {
		BankTransaction transaction =
			succeeded(TransactionType.TRANSFER);

		stubMissingEvent();

		AccountRefView available = missingAccountId == SOURCE_ID
			? accountView(DESTINATION_ID, DESTINATION_REF)
			: accountView(SOURCE_ID, SOURCE_REF);

		when(accounts.findByIdIn(
			List.of(SOURCE_ID, DESTINATION_ID)
		)).thenReturn(List.of(available));

		assertThatIllegalStateException()
			.isThrownBy(() -> service.recordSucceeded(transaction))
			.withMessage("거래 계좌의 참조값을 찾을 수 없습니다.");

		verifyNoInteractions(objectMapper);
		verify(events, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("모의 자금 공급 외의 거래에 출금 계좌가 없으면 거절한다")
	void rejectsMissingSourceForOrdinaryTransaction() {
		BankTransaction transaction =
			succeeded(TransactionType.TRANSFER);

		ReflectionTestUtils.setField(
			transaction,
			"sourceAccountId",
			null
		);

		stubMissingEvent();

		assertThatIllegalStateException()
			.isThrownBy(() -> service.recordSucceeded(transaction))
			.withMessage(
				"모의 자금 공급 외의 거래에는 출금 계좌가 필요합니다."
			);

		verifyNoInteractions(accounts, objectMapper);
		verify(events, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("이벤트 직렬화 실패를 전달하고 outbox를 저장하지 않는다")
	void propagatesSerializationFailure() {
		BankTransaction transaction =
			succeeded(TransactionType.TRANSFER);

		stubMissingEvent();
		stubAccountReferences(transaction);

		IllegalStateException failure =
			new IllegalStateException("테스트용 직렬화 실패");

		when(objectMapper.writeValueAsString(
			any(TransactionSucceededEvent.class)
		)).thenThrow(failure);

		assertThatThrownBy(
			() -> service.recordSucceeded(transaction)
		).isSameAs(failure);

		verify(events, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("이벤트 저장의 무결성 오류를 숨기지 않고 호출부로 전달한다")
	void propagatesEventSaveFailure() {
		BankTransaction transaction =
			succeeded(TransactionType.TRANSFER);

		stubMissingEvent();
		stubAccountReferences(transaction);
		useRealSerialization();

		DataIntegrityViolationException failure =
			new DataIntegrityViolationException(
				"테스트용 이벤트 저장 실패"
			);

		when(events.saveAndFlush(any(OutboxEvent.class)))
			.thenThrow(failure);

		assertThatThrownBy(
			() -> service.recordSucceeded(transaction)
		).isSameAs(failure);
	}

	private void stubMissingEvent() {
		when(events.findByTransactionIdAndEventType(
			TRANSACTION_ID,
			OutboxEvent.TRANSACTION_SUCCEEDED
		)).thenReturn(Optional.empty());
	}

	private void stubAccountReferences(BankTransaction transaction) {
		AccountRefView destination = accountView(
			DESTINATION_ID,
			DESTINATION_REF
		);

		if (transaction.getSourceAccountId() == null) {
			when(accounts.findByIdIn(
				List.of(DESTINATION_ID)
			)).thenReturn(List.of(destination));

			return;
		}

		AccountRefView source = accountView(
			SOURCE_ID,
			SOURCE_REF
		);

		// 조회 결과의 순서와 관계없이 계좌 ID로 연결해야 한다.
		when(accounts.findByIdIn(
			List.of(SOURCE_ID, DESTINATION_ID)
		)).thenReturn(List.of(destination, source));
	}

	private AccountRefView accountView(Long id, String ref) {
		AccountRefView view = mock(AccountRefView.class);

		when(view.getId()).thenReturn(id);
		when(view.getAccountRef()).thenReturn(ref);

		return view;
	}

	private void useRealSerialization() {
		when(objectMapper.writeValueAsString(
			any(TransactionSucceededEvent.class)
		)).thenAnswer(invocation -> {
			TransactionSucceededEvent body = invocation.getArgument(0);

			return jsonMapper.writeValueAsString(body);
		});
	}

	private BankTransaction succeeded(TransactionType type) {
		BankTransaction transaction = requested(type);

		ReflectionTestUtils.setField(
			transaction,
			"id",
			TRANSACTION_ID
		);

		transaction.succeed(TestFixtures.nowUtc());

		return transaction;
	}

	private BankTransaction requested(TransactionType type) {
		return switch (type) {
			case TRANSFER -> BankTransaction.requestTransfer(
				BUSINESS_UUID,
				SOURCE_ID,
				DESTINATION_ID,
				1_000L,
				"송금 고객",
				TestFixtures.nowUtc().minusMinutes(1)
			);

			case PREMIUM -> BankTransaction.requestPremiumPayment(
				123L,
				1L,
				SOURCE_ID,
				DESTINATION_ID,
				301L,
				1_000L,
				"보험료 납부 고객",
				TestFixtures.nowUtc().minusMinutes(1)
			);

			case CLAIM_PAYOUT -> BankTransaction.requestClaimPayout(
				456L,
				SOURCE_ID,
				DESTINATION_ID,
				302L,
				1_000L,
				"테스트 보험사",
				TestFixtures.nowUtc().minusMinutes(1)
			);

			case SALARY -> BankTransaction.requestSalaryPayment(
				789L,
				SOURCE_ID,
				DESTINATION_ID,
				301L,
				302L,
				1_000L,
				"급여 지급 고객",
				TestFixtures.nowUtc().minusMinutes(1)
			);

			case ONE_WON_VERIFICATION ->
				BankTransaction.requestOneWonVerification(
					ClientService.FARM,
					BUSINESS_UUID,
					SOURCE_ID,
					DESTINATION_ID,
					"원뱅킹123456",
					TestFixtures.nowUtc().minusMinutes(1)
				);

			case MOCK_FUNDING -> BankTransaction.requestMockFunding(
				BUSINESS_UUID,
				DESTINATION_ID,
				1_000L,
				TestFixtures.nowUtc().minusMinutes(1)
			);

			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private ClientService expectedClient(TransactionType type) {
		return switch (type) {
			case PREMIUM, CLAIM_PAYOUT -> ClientService.INSURANCE;
			case SALARY, ONE_WON_VERIFICATION -> ClientService.FARM;
			default -> ClientService.WONBANK;
		};
	}
}