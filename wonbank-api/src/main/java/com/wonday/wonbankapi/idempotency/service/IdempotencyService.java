package com.wonday.wonbankapi.idempotency.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiPredicate;
import java.util.function.Function;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;

@Service
public class IdempotencyService {

	private final IdempotencyRequestRepository requests;
	private final Clock clock;
	private final TransactionTemplate transaction;

	public IdempotencyService(IdempotencyRequestRepository requests, Clock clock,
		PlatformTransactionManager transactionManager) {
		this.requests = requests;
		this.clock = clock;

		this.transaction = new TransactionTemplate(transactionManager);
		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	// 기존 호출부는 현재 지문만 비교하는 방식을 그대로 사용한다.
	public IdempotencyResponse execute(ClientService clientService, String operation, String requestKey,
		String fingerprint, Function<Long, IdempotencyResponse> action) {
		return execute(clientService, operation, requestKey, fingerprint, (storedFingerprint, storedPayload) -> false,
			action);
	}

	// 지문 형식이 변경된 서비스는 완료된 과거 기록의 호환성 검증을 제공한다.
	public IdempotencyResponse execute(ClientService clientService, String operation, String requestKey,
		String fingerprint, BiPredicate<String, String> legacyFingerprintMatcher,
		Function<Long, IdempotencyResponse> action) {
		Objects.requireNonNull(legacyFingerprintMatcher, "기존 지문 호환성 검증이 필요합니다.");
		Objects.requireNonNull(action, "처리할 작업이 필요합니다.");

		IdempotencyRequest newRequest = new IdempotencyRequest(clientService, operation, requestKey, fingerprint,
			nowUtc());

		try {
			return Objects.requireNonNull(transaction.execute(
				transactionStatus -> executeInTransaction(newRequest, legacyFingerprintMatcher, action)));
		} catch (DataIntegrityViolationException exception) {
			// 실패한 트랜잭션을 롤백한 뒤 새 트랜잭션에서
			// 동시에 처리된 동일 요청의 결과를 확인한다.
			Optional<IdempotencyResponse> existing = Objects.requireNonNull(transaction.execute(
				transactionStatus -> findExistingResponse(clientService, operation, requestKey, fingerprint,
					legacyFingerprintMatcher)));

			if (existing.isPresent()) {
				return existing.get();
			}

			throw exception;
		}
	}

	private IdempotencyResponse executeInTransaction(IdempotencyRequest newRequest,
		BiPredicate<String, String> legacyFingerprintMatcher, Function<Long, IdempotencyResponse> action) {
		Optional<IdempotencyResponse> existing = findExistingResponse(newRequest.getClientService(),
			newRequest.getOperation(), newRequest.getRequestKey(), newRequest.getRequestFingerprint(),
			legacyFingerprintMatcher);

		if (existing.isPresent()) {
			return existing.get();
		}

		IdempotencyRequest saved = requests.saveAndFlush(newRequest);

		IdempotencyResponse response = Objects.requireNonNull(action.apply(saved.getId()), "작업 처리 결과가 필요합니다.");

		saved.complete(response.statusCode(), response.responsePayload(), nowUtc());

		requests.saveAndFlush(saved);

		return response;
	}

	private Optional<IdempotencyResponse> findExistingResponse(ClientService clientService, String operation,
		String requestKey, String fingerprint, BiPredicate<String, String> legacyFingerprintMatcher) {
		return requests.findByClientServiceAndOperationAndRequestKey(clientService, operation, requestKey)
			.map(existing -> replay(existing, fingerprint, legacyFingerprintMatcher));
	}

	private IdempotencyResponse replay(IdempotencyRequest existing, String fingerprint,
		BiPredicate<String, String> legacyFingerprintMatcher) {
		boolean matches = existing.matchesFingerprint(fingerprint);

		// 현재 지문이 다르더라도 완료된 기록에 한해
		// 저장된 응답을 이용한 이전 버전 지문 검증을 허용한다.
		if (!matches && existing.isCompleted()) {
			matches = legacyFingerprintMatcher.test(existing.getRequestFingerprint(),
				Objects.requireNonNull(existing.getResponsePayload()));
		}

		if (!matches) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "같은 요청 키를 다른 요청 내용에 사용할 수 없습니다.");
		}

		if (!existing.isCompleted()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "아직 완료되지 않은 요청입니다.");
		}

		return new IdempotencyResponse(Objects.requireNonNull(existing.getResponseStatus()),
			Objects.requireNonNull(existing.getResponsePayload()));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}