package com.wonday.farm.banking.onewon.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.banking.onewon.dto.OneWonConfirmApiRequest;
import com.wonday.farm.banking.onewon.dto.OneWonStartApiRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.service.WonbankOneWonConfirmService;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartService;
import com.wonday.farm.member.MemberRole;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(
	value = "/api/me/banking/one-won-verifications",
	produces = MediaType.APPLICATION_JSON_VALUE
)
@RequiredArgsConstructor
public class OneWonVerificationApi {

	private final WonbankOneWonStartService starts;
	private final WonbankOneWonConfirmService confirmations;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<WonbankOneWonStartResponse> start(
		@AuthenticationPrincipal FarmPrincipal principal,
		@Valid @RequestBody OneWonStartApiRequest request
	) {
		long memberId = requireMember(principal);

		WonbankOneWonStartResponse response = starts.start(
			memberId,
			request.requestRef(),
			request.bankCode(),
			request.accountNumber()
		);

		return ResponseEntity.status(HttpStatus.CREATED)
			.cacheControl(CacheControl.noStore())
			.body(response);
	}

	@PostMapping(
		value = "/{requestRef}/confirm",
		consumes = MediaType.APPLICATION_JSON_VALUE
	)
	public ResponseEntity<WonbankOneWonConfirmResponse> confirm(
		@AuthenticationPrincipal FarmPrincipal principal,
		@PathVariable String requestRef,
		@Valid @RequestBody OneWonConfirmApiRequest request
	) {
		long memberId = requireMember(principal);

		WonbankOneWonConfirmResponse response = confirmations.confirm(
			memberId,
			requestRef,
			request.confirmationRef(),
			request.code()
		);

		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(response);
	}

	private long requireMember(FarmPrincipal principal) {
		if (principal == null || principal.memberId() <= 0) {
			throw new ResponseStatusException(
				HttpStatus.UNAUTHORIZED,
				"농업 로그인이 필요합니다."
			);
		}

		if (principal.role() != MemberRole.WORKER
			&& principal.role() != MemberRole.EMPLOYER) {

			throw new ResponseStatusException(
				HttpStatus.FORBIDDEN,
				"고용주와 근로자만 인증을 진행할 수 있습니다."
			);
		}

		return principal.memberId();
	}
}