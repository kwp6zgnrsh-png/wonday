package com.wonday.wonbankapi.admin.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.admin.service.AdminInsurerOperatingAccountService;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountResponse;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/admin/insurers/operating-accounts")
@RequiredArgsConstructor
public class AdminInsurerOperatingAccountApi {

	private final AdminInsurerOperatingAccountService service;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<InsurerOperatingAccountResponse> create(@AuthenticationPrincipal CustomerPrincipal principal,
		@RequestBody InsurerOperatingAccountRequest request) {
		Long administratorId = principal == null ? null : principal.getCustomerId();

		InsurerOperatingAccountResponse response = service.create(administratorId, request);

		HttpStatus status = response.accountCreated() ? HttpStatus.CREATED : HttpStatus.OK;

		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(response);
	}
}