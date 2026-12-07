package com.wonday.farm.banking.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.banking.accountlink.dto.WonbankSalaryAccountResponse;
import com.wonday.farm.banking.accountlink.service.WonbankSalaryAccountQueryService;
import com.wonday.farm.banking.memberlink.dto.WonbankMemberLinkResponse;
import com.wonday.farm.banking.onewon.dto.OneWonCurrentVerificationResponse;
import com.wonday.farm.banking.service.WonbankConnectionQueryService;
import com.wonday.farm.member.MemberRole;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/me/banking", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class WonbankConnectionQueryApi {

	private final WonbankConnectionQueryService queries;
	private final WonbankSalaryAccountQueryService salaryAccounts;

	@GetMapping("/salary-account")
	public ResponseEntity<WonbankSalaryAccountResponse> salaryAccount(
		@AuthenticationPrincipal FarmPrincipal principal) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(salaryAccounts.findMine(requireMember(principal)));
	}

	@GetMapping("/one-won-verifications/current")
	public ResponseEntity<OneWonCurrentVerificationResponse> current(@AuthenticationPrincipal FarmPrincipal principal) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(queries.findCurrentVerification(requireMember(principal)));
	}

	@GetMapping("/member-link")
	public ResponseEntity<WonbankMemberLinkResponse> memberLink(@AuthenticationPrincipal FarmPrincipal principal) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(queries.findMemberLink(requireMember(principal)));
	}

	private long requireMember(FarmPrincipal principal) {
		if (principal == null || principal.memberId() <= 0) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "농업 로그인이 필요합니다.");
		}

		if (principal.role() != MemberRole.WORKER && principal.role() != MemberRole.EMPLOYER) {

			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 원뱅킹 연결을 조회할 수 있습니다.");
		}

		return principal.memberId();
	}
}