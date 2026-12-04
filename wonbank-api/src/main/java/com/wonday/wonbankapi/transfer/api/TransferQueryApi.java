package com.wonday.wonbankapi.transfer.api;

import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.transfer.dto.TransferResultResponse;
import com.wonday.wonbankapi.transfer.service.TransferQueryService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/transfers")
public class TransferQueryApi {

	private final TransferQueryService service;

	@GetMapping(value = "/{transferRef}", produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<TransferResultResponse> findMyTransfer(
		@AuthenticationPrincipal @Nullable CustomerPrincipal principal,
		@PathVariable("transferRef") String transferRef) {
		TransferResultResponse response = service.findMyTransfer(principal == null ? null : principal.getCustomerId(),
			transferRef);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}
}