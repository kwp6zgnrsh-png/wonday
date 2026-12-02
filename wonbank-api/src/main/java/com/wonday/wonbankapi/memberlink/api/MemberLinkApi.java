package com.wonday.wonbankapi.memberlink.api;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.wonbankapi.memberlink.dto.MemberLinkRequest;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkResponse;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.memberlink.service.MemberLinkService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/member-links")
@RequiredArgsConstructor
public class MemberLinkApi {

	private final MemberLinkService memberLinkService;

	@PostMapping
	public MemberLinkResponse link(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@Valid @RequestBody MemberLinkRequest request) {
		return memberLinkService.link(principal.serviceCode(), request);
	}
}