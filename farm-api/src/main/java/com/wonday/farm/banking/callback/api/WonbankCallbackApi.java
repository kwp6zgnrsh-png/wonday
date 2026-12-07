package com.wonday.farm.banking.callback.api;

import java.util.Enumeration;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.service.WonbankCallbackReceiveService;

import jakarta.servlet.http.HttpServletRequest;

/* kwp6zgnrsh */
@RestController
public class WonbankCallbackApi {

	private final WonbankCallbackReceiveService callbacks;

	public WonbankCallbackApi(WonbankCallbackReceiveService callbacks) {
		this.callbacks = callbacks;
	}

	@PostMapping("/api/internal/wonbank/transaction-events")
	public ResponseEntity<Void> receive(HttpServletRequest request, @RequestBody String payload) {
		requireJson(request);
		callbacks.receive(eventKey(request), payload);

		// 수신함 저장이 커밋된 뒤에만 성공 응답한다.
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	private String eventKey(HttpServletRequest request) {
		Enumeration<String> headers = request.getHeaders("Idempotency-Key");

		if (!headers.hasMoreElements()) {
			throw invalidEventKey();
		}

		String value = headers.nextElement();

		if (value == null || headers.hasMoreElements()) {
			throw invalidEventKey();
		}

		return value;
	}

	private void requireJson(HttpServletRequest request) {
		String contentType = request.getContentType();

		if (contentType == null) {
			throw unsupportedContentType();
		}

		try {
			MediaType mediaType = MediaType.parseMediaType(contentType);

			if (!"application".equalsIgnoreCase(mediaType.getType()) || !"json".equalsIgnoreCase(
				mediaType.getSubtype())) {
				throw unsupportedContentType();
			}
		} catch (IllegalArgumentException exception) {
			throw unsupportedContentType();
		}
	}

	private ResponseStatusException invalidEventKey() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Idempotency-Key에 이벤트 UUID 하나를 전달해 주세요.");
	}

	private ResponseStatusException unsupportedContentType() {
		return new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content-Type은 application/json이어야 합니다.");
	}
}