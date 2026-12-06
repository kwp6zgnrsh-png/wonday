package com.wonday.insurance.banking;

import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankCallbackReceiveService {

	private final WonbankCallbackJson json;
	private final WonbankCallbackInboxStore store;

	@Transactional(propagation = Propagation.NEVER)
	public void receive(String idempotencyKey, String payload) {
		String eventRef = normalizeEventRef(idempotencyKey);

		WonbankTransactionSucceededEvent event = json.read(payload);

		if (!eventRef.equals(event.eventRef())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key와 본문의 이벤트 ID가 일치하지 않습니다.");
		}

		try {
			store.receive(event);
		} catch (DataIntegrityViolationException exception) {
			// 실패한 저장 트랜잭션은 이미 롤백됐다.
			// 동일 이벤트를 다른 요청이 먼저 저장했는지 새 트랜잭션으로 확인한다.
			if (store.confirmExisting(event)) {
				return;
			}

			// 같은 이벤트가 없다면 정상 중복으로 판단할 수 없다.
			throw exception;
		}
	}

	private String normalizeEventRef(String value) {
		if (value == null) {
			throw invalidEventRef();
		}

		try {
			String normalized = UUID.fromString(value).toString();

			if (!normalized.equalsIgnoreCase(value)) {
				throw invalidEventRef();
			}

			return normalized;
		} catch (IllegalArgumentException exception) {
			throw invalidEventRef();
		}
	}

	private ResponseStatusException invalidEventRef() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key에 이벤트 UUID 하나를 전달해 주세요.");
	}
}