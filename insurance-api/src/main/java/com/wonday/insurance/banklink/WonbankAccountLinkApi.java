package com.wonday.insurance.banklink;

import java.util.List;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.member.MemberPrincipal;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping("/api/banking/accounts")
@RequiredArgsConstructor
class WonbankAccountLinkApi {

	private final WonbankAccountLinkService service;
	private final WonbankAccountLinkQueryService queries;
	private final WonbankAccountLinkRevokeService revocations;

	@PutMapping("/{purpose}")
	ResponseEntity<WonbankAccountLinkView> connect(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("purpose") Purpose purpose, @Valid @RequestBody WonbankAccountLinkRequest request) {
		WonbankAccountLinkView response = service.connect(member.memberId(), purpose, request);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@GetMapping
	ResponseEntity<List<WonbankAccountLinkView>> find(@AuthenticationPrincipal MemberPrincipal member) {
		List<WonbankAccountLinkView> response = queries.findMyAccounts(member.memberId());

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@DeleteMapping("/{purpose}")
	ResponseEntity<Void> revoke(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("purpose") Purpose purpose) {
		revocations.revoke(member.memberId(), purpose);

		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}
}