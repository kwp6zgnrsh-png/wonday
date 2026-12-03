package com.wonday.wonbankapi.idempotency.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.Status;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("중복 요청 처리 서비스")
class IdempotencyServiceTest {

	private static final ClientService CLIENT_SERVICE = ClientService.FARM;
	private static final String OPERATION = "ACCOUNT_VERIFY";
	private static final String REQUEST_KEY = "6f846e21-b992-4b61-a14b-63013775f683";
	private static final String FINGERPRINT = "a".repeat(64);
	private static final Long REQUEST_ID = 10L;

	private static final String RESPONSE_JSON = "{\"result\":\"VERIFIED\"}";

	@Mock
	private IdempotencyRequestRepository requests;

	@Mock
	private PlatformTransactionManager transactionManager;

	@Mock
	private Function<Long, IdempotencyResponse> action;

	private IdempotencyService service;

	@BeforeEach
	void setUp() {
		when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenAnswer(
			invocation -> new SimpleTransactionStatus());

		service = new IdempotencyService(requests, TestFixtures.CLOCK, transactionManager);
	}

	@Test
	@DisplayName("새 요청은 작업을 실행하고 응답을 완료 상태로 저장한다")
	void executesAndCompletesNewRequest() {
		stubMissingRequest();
		stubInsert();

		IdempotencyResponse expected = new IdempotencyResponse(200, RESPONSE_JSON);

		when(action.apply(REQUEST_ID)).thenReturn(expected);

		IdempotencyResponse result = execute();

		assertThat(result).isEqualTo(expected);
		verify(action).apply(REQUEST_ID);

		ArgumentCaptor<IdempotencyRequest> captor = ArgumentCaptor.forClass(IdempotencyRequest.class);

		verify(requests, times(2)).saveAndFlush(captor.capture());

		IdempotencyRequest saved = captor.getAllValues().getLast();

		assertThat(saved.getId()).isEqualTo(REQUEST_ID);
		assertThat(saved.getClientService()).isEqualTo(CLIENT_SERVICE);
		assertThat(saved.getOperation()).isEqualTo(OPERATION);
		assertThat(saved.getRequestKey()).isEqualTo(REQUEST_KEY);
		assertThat(saved.getRequestFingerprint()).isEqualTo(FINGERPRINT);
		assertThat(saved.getStatus()).isEqualTo(Status.COMPLETED);
		assertThat(saved.getResponseStatus()).isEqualTo(200);
		assertThat(saved.getResponsePayload()).isEqualTo(RESPONSE_JSON);
		assertThat(saved.getCreatedAt()).isEqualTo(TestFixtures.nowUtc());
		assertThat(saved.getCompletedAt()).isEqualTo(TestFixtures.nowUtc());

		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("거절 응답도 완료 결과로 저장한다")
	void storesRejectedResponse() {
		stubMissingRequest();
		stubInsert();

		IdempotencyResponse rejected = new IdempotencyResponse(403, "{\"result\":\"NOT_AUTHORIZED\"}");

		when(action.apply(REQUEST_ID)).thenReturn(rejected);

		assertThat(execute()).isEqualTo(rejected);

		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("완료된 동일 요청은 작업을 다시 실행하지 않고 기존 응답을 반환한다")
	void replaysCompletedRequest() {
		stubExisting(completedRequest(FINGERPRINT));

		IdempotencyResponse result = execute();

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(RESPONSE_JSON);

		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("같은 요청 키에 다른 내용이 들어오면 409로 거부한다")
	void rejectsDifferentFingerprint() {
		stubExisting(completedRequest("b".repeat(64)));

		assertThatThrownBy(this::execute).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());
		verify(transactionManager).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("기존 요청이 아직 처리 중이면 409로 거부한다")
	void rejectsProcessingRequest() {
		stubExisting(
			new IdempotencyRequest(CLIENT_SERVICE, OPERATION, REQUEST_KEY, FINGERPRINT, TestFixtures.nowUtc()));

		assertThatThrownBy(this::execute).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("작업에서 예외가 발생하면 커밋하지 않고 롤백한다")
	void rollsBackWhenActionFails() {
		stubMissingRequest();
		stubInsert();

		IllegalStateException failure = new IllegalStateException("테스트 작업 실패");

		when(action.apply(REQUEST_ID)).thenThrow(failure);

		assertThatThrownBy(this::execute).isSameAs(failure);

		// 요청 생성 이후 완료 저장까지 진행하지 않는다.
		verify(requests).saveAndFlush(any(IdempotencyRequest.class));
		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("작업 결과가 null이면 롤백한다")
	void rollsBackWhenActionReturnsNull() {
		stubMissingRequest();
		stubInsert();

		when(action.apply(REQUEST_ID)).thenReturn(null);

		assertThatThrownBy(this::execute).isInstanceOf(NullPointerException.class);

		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("INSERT 충돌 후 새 트랜잭션에서 완료 결과를 찾아 반환한다")
	void replaysAfterConcurrentInsertConflict() {
		DataIntegrityViolationException duplicate = new DataIntegrityViolationException("테스트 중복 요청");

		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.empty(), Optional.of(completedRequest(FINGERPRINT)));

		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenThrow(duplicate);

		IdempotencyResponse result = execute();

		assertThat(result).isEqualTo(new IdempotencyResponse(200, RESPONSE_JSON));

		verifyNoInteractions(action);

		ArgumentCaptor<TransactionDefinition> captor = ArgumentCaptor.forClass(TransactionDefinition.class);

		verify(transactionManager, times(2)).getTransaction(captor.capture());

		for (TransactionDefinition definition : captor.getAllValues()) {
			assertThat(definition.getPropagationBehavior()).isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
			assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_READ_COMMITTED);
		}

		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("INSERT 충돌 후 발견한 요청의 내용이 다르면 409이다")
	void rejectsDifferentFingerprintAfterInsertConflict() {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.empty(), Optional.of(completedRequest("b".repeat(64))));

		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenThrow(
			new DataIntegrityViolationException("테스트 충돌"));

		assertThatThrownBy(this::execute).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

		verifyNoInteractions(action);
	}

	@Test
	@DisplayName("무결성 오류 후 동일 요청 기록이 없으면 원래 오류를 전달한다")
	void propagatesUnrelatedIntegrityFailure() {
		stubMissingRequest();

		DataIntegrityViolationException failure = new DataIntegrityViolationException("다른 제약 위반");

		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenThrow(failure);

		assertThatThrownBy(this::execute).isSameAs(failure);

		verifyNoInteractions(action);
		verify(requests, times(2)).findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY);
	}

	private IdempotencyResponse execute() {
		return service.execute(CLIENT_SERVICE, OPERATION, REQUEST_KEY, FINGERPRINT, action);
	}

	private void stubMissingRequest() {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.empty());
	}

	private void stubExisting(IdempotencyRequest existing) {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.of(existing));
	}

	private void stubInsert() {
		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenAnswer(invocation -> {
			IdempotencyRequest request = invocation.getArgument(0);

			if (request.getId() == null) {
				ReflectionTestUtils.setField(request, "id", REQUEST_ID);
			}

			return request;
		});
	}

	private IdempotencyRequest completedRequest(String fingerprint) {
		IdempotencyRequest request = new IdempotencyRequest(CLIENT_SERVICE, OPERATION, REQUEST_KEY, fingerprint,
			TestFixtures.nowUtc().minusSeconds(1));

		request.complete(200, RESPONSE_JSON, TestFixtures.nowUtc());

		return request;
	}
}