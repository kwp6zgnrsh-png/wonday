package com.wonday.wonbankapi.account.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.account.dto.AccountOpenResponse;
import com.wonday.wonbankapi.account.dto.AccountSummaryResponse;
import com.wonday.wonbankapi.account.service.AccountOpenService;
import com.wonday.wonbankapi.account.service.AccountQueryService;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountApi {

	private final AccountOpenService openService;
	private final AccountQueryService queryService;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public AccountOpenResponse open(@AuthenticationPrincipal CustomerPrincipal principal) {
		return openService.open(principal.getCustomerId());
	}

	@GetMapping
	public List<AccountSummaryResponse> findMyAccounts(@AuthenticationPrincipal CustomerPrincipal principal) {
		return queryService.findMyAccounts(principal.getCustomerId());
	}
}