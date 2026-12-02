package com.wonday.wonbankapi.idempotency.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;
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

	public IdempotencyResponse execute(ClientService clientService, String operation, String requestKey,
		String fingerprint, Function<Long, IdempotencyResponse> action) {
		Objects.requireNonNull(action, "처리할 작업이 필요합니다.");

		// 엔티티 생성 시 서비스·작업·키·지문의 입력 형식도 검증한다.
		IdempotencyRequest newRequest = new IdempotencyRequest(clientService, operation, requestKey, fingerprint,
			nowUtc());

		try {
			return Objects.requireNonNull(
				transaction.execute(transactionStatus -> executeInTransaction(newRequest, action)));
		} catch (DataIntegrityViolationException exception) {
			// 실패한 트랜잭션은 이미 롤백된 상태다.
			// 동시에 들어온 다른 요청이 완료했는지 새 트랜잭션에서 조회한다.
			Optional<IdempotencyResponse> existing = Objects.requireNonNull(transaction.execute(
				transactionStatus -> findExistingResponse(clientService, operation, requestKey, fingerprint)));

			if (existing.isPresent()) {
				return existing.get();
			}

			// 동일 요청 기록이 없으면 다른 무결성 오류이므로 그대로 전달한다.
			throw exception;
		}
	}

	private IdempotencyResponse executeInTransaction(IdempotencyRequest newRequest,
		Function<Long, IdempotencyResponse> action) {
		Optional<IdempotencyResponse> existing = findExistingResponse(newRequest.getClientService(),
			newRequest.getOperation(), newRequest.getRequestKey(), newRequest.getRequestFingerprint());

		if (existing.isPresent()) {
			return existing.get();
		}

		// 실제 INSERT를 실행하여 DB UNIQUE 제약으로 동시 요청을 조정한다.
		IdempotencyRequest saved = requests.saveAndFlush(newRequest);

		IdempotencyResponse response = Objects.requireNonNull(action.apply(saved.getId()), "작업 처리 결과가 필요합니다.");

		saved.complete(response.statusCode(), response.responsePayload(), nowUtc());

		requests.saveAndFlush(saved);

		return response;
	}

	private Optional<IdempotencyResponse> findExistingResponse(ClientService clientService, String operation,
		String requestKey, String fingerprint) {
		return requests.findByClientServiceAndOperationAndRequestKey(clientService, operation, requestKey)
			.map(existing -> replay(existing, fingerprint));
	}

	private IdempotencyResponse replay(IdempotencyRequest existing, String fingerprint) {
		if (!existing.matchesFingerprint(fingerprint)) {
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