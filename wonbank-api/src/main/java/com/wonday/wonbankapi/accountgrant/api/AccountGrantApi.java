package com.wonday.wonbankapi.accountgrant.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.accountgrant.dto.AccountGrantRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantQueryService;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantRevokeService;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantService;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/account-grants")
@RequiredArgsConstructor
public class AccountGrantApi {

	private final AccountGrantService grantService;
	private final AccountGrantQueryService queryService;
	private final AccountGrantRevokeService revokeService;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public AccountGrantResponse create(@AuthenticationPrincipal CustomerPrincipal principal,
		@Valid @RequestBody AccountGrantRequest request) {

		return grantService.create(principal.getCustomerId(), request);
	}

	@GetMapping
	public List<AccountGrantResponse> findMyGrants(@AuthenticationPrincipal CustomerPrincipal principal) {

		return queryService.findMyGrants(principal.getCustomerId());
	}

	@DeleteMapping("/{grantRef}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void revoke(@AuthenticationPrincipal CustomerPrincipal principal, @PathVariable String grantRef) {

		revokeService.revoke(principal.getCustomerId(), grantRef);
	}
}