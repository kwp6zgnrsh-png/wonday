package com.wonday.insurance.banking;

import java.util.Enumeration;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequiredArgsConstructor
class WonbankCallbackApi {

	private final WonbankCallbackReceiveService callbacks;

	@PostMapping(value = "/api/internal/wonbank/transaction-events", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Void> receive(HttpServletRequest request, @RequestBody String payload) {
		callbacks.receive(eventKey(request), payload);

		// 수신함 저장 트랜잭션이 커밋된 뒤에만 성공 응답한다.
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	private String eventKey(HttpServletRequest request) {
		Enumeration<String> values = request.getHeaders("Idempotency-Key");

		if (!values.hasMoreElements()) {
			throw invalidEventKey();
		}

		String value = values.nextElement();

		if (value == null || values.hasMoreElements()) {
			throw invalidEventKey();
		}

		return value;
	}

	private ResponseStatusException invalidEventKey() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key 헤더에 이벤트 UUID 하나를 전달해 주세요.");
	}
}