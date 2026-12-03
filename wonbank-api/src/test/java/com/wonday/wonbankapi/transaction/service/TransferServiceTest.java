package com.wonday.wonbankapi.transfer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.dto.TransferResponse;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("일반 이체 서비스 단위 테스트")
class TransferServiceTest {

	private static final Long CUSTOMER_ID = 1L;

	private static final String TRANSFER_REF = "33333333-4444-4555-8666-777777777777";

	private static final String SOURCE_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String DESTINATION_NUMBER = "1002123456789";

	private static final String DESTINATION_HMAC = "a".repeat(64);

	// 합성 HMAC을 사용해 Python hashlib로 독립 계산한 v1 요청 지문.
	private static final String FINGERPRINT_V1 = "ee6e379186ca3aedd762b1c53f06b58141c935f6b040d859ed71245060288cfa";

	private static final TransferRequest REQUEST = new TransferRequest(TRANSFER_REF, SOURCE_REF, "020",
		DESTINATION_NUMBER, 1_000L);

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, "{\"stored\":true}");

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private AccountNumberCrypto accountCrypto;

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private TransferProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	private TransferService service;
	private BankCustomer customer;

	@BeforeEach
	void setUp() {
		service = new TransferService(customers, accountCrypto, idempotencyService, processor, objectMapper);

		customer = TestFixtures.customer(CUSTOMER_ID);
	}

	@Test
	@DisplayName("고객과 이체 정보를 v1 지문으로 계산해 멱등성 서비스에 전달한다")
	void delegatesWithCompatibleFingerprint() {
		allowCustomer();
		allowDestinationFingerprint();
		returnStoredResponse();

		IdempotencyResponse result = service.transfer(CUSTOMER_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(accountCrypto).fingerprint("020", DESTINATION_NUMBER);

		verify(idempotencyService).execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"), eq(TRANSFER_REF),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("저장된 응답을 반환할 때 실제 이체를 다시 실행하지 않는다")
	void replayDoesNotExecuteTransfer() {
		allowCustomer();
		allowDestinationFingerprint();
		returnStoredResponse();

		IdempotencyResponse result = service.transfer(CUSTOMER_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 이체하고 응답을 직렬화한다")
	void executesTransferInsideCallback() {
		allowCustomer();
		allowDestinationFingerprint();

		TransferResponse response = response();
		String payload = "{\"transferRef\":\"" + TRANSFER_REF + "\"}";

		when(processor.process(CUSTOMER_ID, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(payload);

		executeCallback();

		IdempotencyResponse result = service.transfer(CUSTOMER_ID, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(payload);

		verify(processor).process(CUSTOMER_ID, REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@Test
	@DisplayName("고객 ID가 없으면 저장소나 멱등성 조회 전에 401로 거절한다")
	void rejectsMissingCustomerId() {
		assertHttpStatus(() -> service.transfer(null, REQUEST), 401);

		verifyNoInteractions(customers, accountCrypto, idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("DB에 고객이 없으면 멱등성 조회 전에 401로 거절한다")
	void rejectsDeletedCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> service.transfer(CUSTOMER_ID, REQUEST), 401);

		assertNoTransferInteractions();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴한 고객은 기존 응답도 조회할 수 없다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		allowCustomer();

		assertHttpStatus(() -> service.transfer(CUSTOMER_ID, REQUEST), 403);

		assertNoTransferInteractions();
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("법인 또는 시스템 고객은 개인 이체 서비스를 사용할 수 없다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		ReflectionTestUtils.setField(customer, "customerType", type);
		allowCustomer();

		assertHttpStatus(() -> service.transfer(CUSTOMER_ID, REQUEST), 403);

		assertNoTransferInteractions();
	}

	@Test
	@DisplayName("성공 응답 재조회 전에도 현재 고객 상태를 다시 확인한다")
	void rechecksCustomerBeforeReplay() {
		allowCustomer();
		allowDestinationFingerprint();
		returnStoredResponse();

		assertThat(service.transfer(CUSTOMER_ID, REQUEST)).isSameAs(STORED_RESPONSE);

		ReflectionTestUtils.setField(customer, "status", CustomerStatus.SUSPENDED);

		assertHttpStatus(() -> service.transfer(CUSTOMER_ID, REQUEST), 403);

		verify(customers, times(2)).findById(CUSTOMER_ID);

		verify(idempotencyService, times(1)).execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"),
			eq(TRANSFER_REF), anyString(), any());
	}

	@Test
	@DisplayName("하이픈 유무와 UUID 대소문자 차이는 동일 요청 지문으로 처리한다")
	void normalizesEquivalentRequest() {
		allowCustomer();
		allowDestinationFingerprint();
		returnStoredResponse();

		TransferRequest formattedRequest = new TransferRequest(TRANSFER_REF, "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE",
			"020", "1002-123-456789", 1_000L);

		service.transfer(CUSTOMER_ID, REQUEST);
		service.transfer(CUSTOMER_ID, formattedRequest);

		verify(accountCrypto, times(2)).fingerprint("020", DESTINATION_NUMBER);

		verify(idempotencyService, times(2)).execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"),
			eq(TRANSFER_REF), eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("고객이나 출금 계좌 또는 입금 정보와 금액이 달라지면 지문도 달라진다")
	void changedTransferDetailsChangeFingerprint() {
		allowCustomer();

		when(customers.findById(2L)).thenReturn(Optional.of(TestFixtures.customer(2L)));

		when(accountCrypto.fingerprint(anyString(), anyString())).thenAnswer(invocation -> {
			String number = invocation.getArgument(1);

			return DESTINATION_NUMBER.equals(number) ? DESTINATION_HMAC : "b".repeat(64);
		});

		returnStoredResponse();

		service.transfer(CUSTOMER_ID, REQUEST);

		service.transfer(CUSTOMER_ID, new TransferRequest(TRANSFER_REF, SOURCE_REF, "020", DESTINATION_NUMBER, 2_000L));

		service.transfer(CUSTOMER_ID,
			new TransferRequest(TRANSFER_REF, "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff", "020", DESTINATION_NUMBER,
				1_000L));

		service.transfer(CUSTOMER_ID, new TransferRequest(TRANSFER_REF, SOURCE_REF, "020", "1002987654321", 1_000L));

		service.transfer(CUSTOMER_ID, new TransferRequest(TRANSFER_REF, SOURCE_REF, "004", DESTINATION_NUMBER, 1_000L));

		service.transfer(2L, REQUEST);

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(6)).execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"),
			eq(TRANSFER_REF), fingerprints.capture(), any());

		List<String> values = fingerprints.getAllValues();

		assertThat(values).hasSize(6).doesNotHaveDuplicates();
		assertThat(values.getFirst()).isEqualTo(FINGERPRINT_V1);
	}

	@Test
	@DisplayName("계좌번호 지문 계산에서 입력 오류가 발생하면 400으로 처리한다")
	void invalidAccountNumberDoesNotReachIdempotencyService() {
		allowCustomer();

		when(accountCrypto.fingerprint("020", DESTINATION_NUMBER)).thenThrow(new IllegalArgumentException("잘못된 계좌번호"));

		assertHttpStatus(() -> service.transfer(CUSTOMER_ID, REQUEST), 400);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("이체 처리 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		allowCustomer();
		allowDestinationFingerprint();

		IllegalStateException failure = new IllegalStateException("테스트용 이체 처리 실패");

		when(processor.process(CUSTOMER_ID, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.transfer(CUSTOMER_ID, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		allowCustomer();
		allowDestinationFingerprint();

		TransferResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(CUSTOMER_ID, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.transfer(CUSTOMER_ID, REQUEST)).isSameAs(failure);
	}

	private TransferResponse response() {
		return new TransferResponse(TRANSFER_REF, "22222222-3333-4444-8555-666666666666", SOURCE_REF, "020", "6789",
			1_000L, "KRW", OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void allowCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
	}

	private void allowDestinationFingerprint() {
		when(accountCrypto.fingerprint("020", DESTINATION_NUMBER)).thenReturn(DESTINATION_HMAC);
	}

	private void returnStoredResponse() {
		when(
			idempotencyService.execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"), eq(TRANSFER_REF), anyString(),
				any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(
			idempotencyService.execute(eq(ClientService.WONBANK), eq("ACCOUNT_TRANSFER"), eq(TRANSFER_REF), anyString(),
				any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(501L);
		});
	}

	private void assertNoTransferInteractions() {
		verifyNoInteractions(accountCrypto, idempotencyService, processor, objectMapper);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}