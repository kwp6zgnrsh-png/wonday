package com.wonday.insurance.banklink;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/banking/member-link", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
class WonbankMemberLinkApi {

	private final WonbankMemberLinkService service;
	private final WonbankMemberLinkQueryService queries;

	@PostMapping
	ResponseEntity<WonbankMemberLinkView> link(@AuthenticationPrincipal MemberPrincipal member) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.link(member.memberId()));
	}

	@GetMapping
	ResponseEntity<WonbankMemberLinkView> find(@AuthenticationPrincipal MemberPrincipal member) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.find(member.memberId()));
	}
}