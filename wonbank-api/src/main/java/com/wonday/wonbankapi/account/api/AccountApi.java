package com.wonday.wonbankapi.account.api;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.account.dto.AccountOpenResponse;
import com.wonday.wonbankapi.account.dto.AccountSummaryResponse;
import com.wonday.wonbankapi.account.dto.AccountTransactionPageResponse;
import com.wonday.wonbankapi.account.service.AccountOpenService;
import com.wonday.wonbankapi.account.service.AccountQueryService;
import com.wonday.wonbankapi.account.service.AccountTransactionQueryService;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/accounts")
@RequiredArgsConstructor
public class AccountApi {

	private final AccountOpenService openService;
	private final AccountQueryService queryService;
	private final AccountTransactionQueryService transactionQueryService;

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public AccountOpenResponse open(@AuthenticationPrincipal CustomerPrincipal principal) {
		return openService.open(principal.getCustomerId());
	}

	@GetMapping
	public List<AccountSummaryResponse> findMyAccounts(@AuthenticationPrincipal CustomerPrincipal principal) {
		return queryService.findMyAccounts(principal.getCustomerId());
	}

	@GetMapping("/{accountRef}/transactions")
	public ResponseEntity<AccountTransactionPageResponse> findMyTransactions(
		@AuthenticationPrincipal CustomerPrincipal principal, @PathVariable String accountRef,
		@RequestParam(name = "cursor", required = false) Long cursor,
		@RequestParam(name = "size", defaultValue = "20") int size) {
		AccountTransactionPageResponse response = transactionQueryService.findMyTransactions(principal.getCustomerId(),
			accountRef, cursor, size);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}
}