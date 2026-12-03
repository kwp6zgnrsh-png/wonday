package com.wonday.wonbankapi.idempotency.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("멱등성 서비스의 이전 버전 응답 재조회 테스트")
class IdempotencyLegacyReplayTest {

	private static final ClientService CLIENT_SERVICE = ClientService.INSURANCE;

	private static final String OPERATION = "PREMIUM_PAYMENT";
	private static final String REQUEST_KEY = "premium:123:1";

	private static final String CURRENT_FINGERPRINT = "a".repeat(64);
	private static final String LEGACY_FINGERPRINT = "b".repeat(64);

	private static final Long REQUEST_ID = 10L;

	private static final String RESPONSE_JSON = """
		{
		  "transactionRef": "33333333-4444-4555-8666-777777777777",
		  "insurerAccountRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff"
		}
		""";

	@Mock
	private IdempotencyRequestRepository requests;

	@Mock
	private PlatformTransactionManager transactionManager;

	@Mock
	private BiPredicate<String, String> legacyMatcher;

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
	@DisplayName("현재 지문이 일치하면 이전 버전 검증 없이 저장된 응답을 반환한다")
	void replaysCurrentFingerprintWithoutLegacyCheck() {
		stubExisting(completedRequest(CURRENT_FINGERPRINT));

		IdempotencyResponse result = execute();

		assertStoredResponse(result);

		verifyNoInteractions(legacyMatcher, action);
		verify(requests, never()).saveAndFlush(any());

		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("이전 버전 지문 검증에 성공하면 기존 응답을 반환하고 기록을 유지한다")
	void replaysCompatibleLegacyFingerprint() {
		IdempotencyRequest existing = completedRequest(LEGACY_FINGERPRINT);

		stubExisting(existing);

		when(legacyMatcher.test(LEGACY_FINGERPRINT, RESPONSE_JSON)).thenReturn(true);

		IdempotencyResponse result = execute();

		assertStoredResponse(result);
		assertThat(existing.getRequestFingerprint()).isEqualTo(LEGACY_FINGERPRINT);

		verify(legacyMatcher).test(LEGACY_FINGERPRINT, RESPONSE_JSON);
		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());

		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("이전 버전 지문도 일치하지 않으면 409를 반환한다")
	void rejectsIncompatibleLegacyFingerprint() {
		stubExisting(completedRequest(LEGACY_FINGERPRINT));

		when(legacyMatcher.test(LEGACY_FINGERPRINT, RESPONSE_JSON)).thenReturn(false);

		assertConflict();

		verify(legacyMatcher).test(LEGACY_FINGERPRINT, RESPONSE_JSON);
		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());

		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	@ParameterizedTest
	@ValueSource(strings = {"a", "b"})
	@DisplayName("처리 중인 요청은 지문 종류와 관계없이 이전 버전 검증 없이 409를 반환한다")
	void rejectsProcessingRequestWithoutLegacyCheck(String character) {
		IdempotencyRequest processing = new IdempotencyRequest(CLIENT_SERVICE, OPERATION, REQUEST_KEY,
			character.repeat(64), TestFixtures.nowUtc());

		stubExisting(processing);

		assertConflict();

		verifyNoInteractions(legacyMatcher, action);
		verify(requests, never()).saveAndFlush(any());

		verify(transactionManager).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("새 요청은 이전 버전 검증 없이 작업을 실행하고 현재 지문으로 저장한다")
	void executesNewRequestWithCurrentFingerprint() {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.empty());

		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenAnswer(invocation -> {
			IdempotencyRequest request = invocation.getArgument(0);

			if (request.getId() == null) {
				ReflectionTestUtils.setField(request, "id", REQUEST_ID);
			}

			return request;
		});

		IdempotencyResponse expected = new IdempotencyResponse(200, RESPONSE_JSON);

		when(action.apply(REQUEST_ID)).thenReturn(expected);

		IdempotencyResponse result = execute();

		assertThat(result).isEqualTo(expected);

		verify(action).apply(REQUEST_ID);
		verifyNoInteractions(legacyMatcher);

		verify(requests, times(2)).saveAndFlush(
			argThat(request -> CURRENT_FINGERPRINT.equals(request.getRequestFingerprint())));

		verify(transactionManager).commit(any(TransactionStatus.class));
		verify(transactionManager, never()).rollback(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("동시 INSERT 충돌 후 발견한 이전 버전 완료 응답도 재조회한다")
	void replaysLegacyResponseAfterInsertConflict() {
		stubInsertConflict(completedRequest(LEGACY_FINGERPRINT));

		when(legacyMatcher.test(LEGACY_FINGERPRINT, RESPONSE_JSON)).thenReturn(true);

		IdempotencyResponse result = execute();

		assertStoredResponse(result);

		verify(legacyMatcher).test(LEGACY_FINGERPRINT, RESPONSE_JSON);
		verifyNoInteractions(action);

		verify(requests).saveAndFlush(any(IdempotencyRequest.class));

		verify(transactionManager, times(2)).getTransaction(any(TransactionDefinition.class));

		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("동시 INSERT 충돌 후 발견한 이전 버전 지문이 다르면 409를 반환한다")
	void rejectsIncompatibleLegacyResponseAfterInsertConflict() {
		stubInsertConflict(completedRequest(LEGACY_FINGERPRINT));

		when(legacyMatcher.test(LEGACY_FINGERPRINT, RESPONSE_JSON)).thenReturn(false);

		assertConflict();

		verify(legacyMatcher).test(LEGACY_FINGERPRINT, RESPONSE_JSON);
		verifyNoInteractions(action);

		verify(transactionManager, times(2)).rollback(any(TransactionStatus.class));

		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	@Test
	@DisplayName("이전 버전 검증 중 오류가 발생하면 작업을 실행하지 않고 오류를 전달한다")
	void propagatesLegacyValidationFailure() {
		stubExisting(completedRequest(LEGACY_FINGERPRINT));

		IllegalStateException failure = new IllegalStateException("저장된 응답 검증 실패");

		when(legacyMatcher.test(LEGACY_FINGERPRINT, RESPONSE_JSON)).thenThrow(failure);

		assertThatThrownBy(this::execute).isSameAs(failure);

		verifyNoInteractions(action);
		verify(requests, never()).saveAndFlush(any());

		verify(transactionManager).rollback(any(TransactionStatus.class));
		verify(transactionManager, never()).commit(any(TransactionStatus.class));
	}

	private IdempotencyResponse execute() {
		return service.execute(CLIENT_SERVICE, OPERATION, REQUEST_KEY, CURRENT_FINGERPRINT, legacyMatcher, action);
	}

	private void assertConflict() {
		assertThatThrownBy(this::execute).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));
	}

	private void assertStoredResponse(IdempotencyResponse response) {
		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.responsePayload()).isEqualTo(RESPONSE_JSON);
	}

	private void stubExisting(IdempotencyRequest existing) {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.of(existing));
	}

	private void stubInsertConflict(IdempotencyRequest completed) {
		when(requests.findByClientServiceAndOperationAndRequestKey(CLIENT_SERVICE, OPERATION, REQUEST_KEY)).thenReturn(
			Optional.empty(), Optional.of(completed));

		when(requests.saveAndFlush(any(IdempotencyRequest.class))).thenThrow(
			new DataIntegrityViolationException("테스트용 동시 요청 충돌"));
	}

	private IdempotencyRequest completedRequest(String fingerprint) {
		IdempotencyRequest request = new IdempotencyRequest(CLIENT_SERVICE, OPERATION, REQUEST_KEY, fingerprint,
			TestFixtures.nowUtc().minusSeconds(1));

		request.complete(200, RESPONSE_JSON, TestFixtures.nowUtc());

		return request;
	}
}