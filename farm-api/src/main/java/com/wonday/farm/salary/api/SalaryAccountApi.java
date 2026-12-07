package com.wonday.farm.salary.api;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.banking.accountlink.service.WonbankAccountLinkService;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.dto.SalaryAccountResponse;
import com.wonday.farm.salary.exception.SalaryAccountException;
import com.wonday.farm.salary.service.SalaryAccountService;

import jakarta.validation.Valid;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/me/salary-account", produces = "application/json;charset=UTF-8")
public class SalaryAccountApi {

	private final SalaryAccountService accounts;
	private final WonbankAccountLinkService accountLinks;

	public SalaryAccountApi(SalaryAccountService accounts, WonbankAccountLinkService accountLinks) {
		this.accounts = accounts;
		this.accountLinks = accountLinks;
	}

	@GetMapping
	public ResponseEntity<SalaryAccountResponse> findMine(@AuthenticationPrincipal FarmPrincipal principal) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(accounts.findMine(memberId(principal)));
	}

	@PutMapping(consumes = "application/json")
	public ResponseEntity<SalaryAccountResponse> replace(@AuthenticationPrincipal FarmPrincipal principal,
		@Valid @RequestBody SalaryAccountRequest request) {
		long memberId = memberId(principal);

		boolean hasAccountRef = request.accountRef() != null;
		boolean hasGrantRef = request.grantRef() != null;

		if (hasAccountRef != hasGrantRef) {
			throw SalaryAccountException.invalid();
		}

		SalaryAccountResponse response;

		if (hasAccountRef) {
			response = accountLinks.register(memberId, request);
		} else {
			response = accounts.replace(memberId, request);
		}

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@DeleteMapping
	public ResponseEntity<Void> remove(@AuthenticationPrincipal FarmPrincipal principal, @RequestParam String version) {
		long memberId = memberId(principal);

		if (version == null || !version.matches("[0-9]{1,19}")) {
			throw SalaryAccountException.invalid();
		}

		long expectedVersion;

		try {
			expectedVersion = Long.parseLong(version);
		} catch (NumberFormatException exception) {
			throw SalaryAccountException.invalid();
		}

		accounts.remove(memberId, expectedVersion);

		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	private long memberId(FarmPrincipal principal) {
		if (principal == null || principal.memberId() <= 0 || (principal.role() != MemberRole.WORKER
			&& principal.role() != MemberRole.EMPLOYER)) {

			throw SalaryAccountException.forbidden();
		}

		return principal.memberId();
	}
}