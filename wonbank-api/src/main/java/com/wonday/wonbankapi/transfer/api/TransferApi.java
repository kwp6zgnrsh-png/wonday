package com.wonday.wonbankapi.transfer.api;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.service.TransferService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/transfers")
@RequiredArgsConstructor
public class TransferApi {

	private final TransferService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> transfer(@AuthenticationPrincipal CustomerPrincipal principal,
		@RequestBody TransferRequest request) {
		Long customerId = principal == null ? null : principal.getCustomerId();

		IdempotencyResponse response = service.transfer(customerId, request);

		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}
}