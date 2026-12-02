package com.wonday.wonbankapi.onewon.api;

import java.util.Enumeration;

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

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonStartRequest;
import com.wonday.wonbankapi.onewon.service.OneWonConfirmService;
import com.wonday.wonbankapi.onewon.service.OneWonStartService;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/internal/one-won-verifications")
@RequiredArgsConstructor
public class OneWonVerificationApi {

	private final OneWonStartService startService;
	private final OneWonConfirmService confirmService;

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> start(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@Valid @RequestBody OneWonStartRequest request, HttpServletRequest httpRequest) {
		ServiceCode serviceCode = requireService(principal);

		return respond(startService.start(serviceCode, readRequestKey(httpRequest), request));
	}

	@PostMapping(value = "/{verificationRef}/confirm", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<String> confirm(@AuthenticationPrincipal MemberLinkServicePrincipal principal,
		@PathVariable String verificationRef, @Valid @RequestBody OneWonConfirmRequest request,
		HttpServletRequest httpRequest) {
		ServiceCode serviceCode = requireService(principal);

		return respond(confirmService.confirm(serviceCode, verificationRef, readRequestKey(httpRequest), request));
	}

	private ServiceCode requireService(MemberLinkServicePrincipal principal) {
		if (principal == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		return principal.serviceCode();
	}

	private ResponseEntity<String> respond(IdempotencyResponse response) {
		return ResponseEntity.status(response.statusCode())
			.contentType(MediaType.APPLICATION_JSON)
			.cacheControl(CacheControl.noStore())
			.body(response.responsePayload());
	}

	private String readRequestKey(HttpServletRequest request) {
		Enumeration<String> values = request.getHeaders("Idempotency-Key");

		if (!values.hasMoreElements()) {
			throw invalidRequestKey();
		}

		String value = values.nextElement();

		if (values.hasMoreElements() || value == null || !value.matches("[\\x21-\\x7E]{1,100}")) {
			throw invalidRequestKey();
		}

		return value;
	}

	private ResponseStatusException invalidRequestKey() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST,
			"Idempotency-Key 헤더는 하나만 전달해야 하며, " + "공백 없는 ASCII 문자 1~100자여야 합니다.");
	}
}