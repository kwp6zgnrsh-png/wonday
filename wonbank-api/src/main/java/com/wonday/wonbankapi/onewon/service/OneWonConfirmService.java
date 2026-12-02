package com.wonday.wonbankapi.onewon.service;

import java.util.Objects;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.onewon.crypto.OneWonCodeCrypto;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmRequest;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository.ConfirmationTarget;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OneWonConfirmService {

	public static final String OPERATION = "ONE_WON_CONFIRM";

	private final OneWonVerificationRepository verifications;
	private final OneWonCodeCrypto codeCrypto;
	private final IdempotencyService idempotencyService;
	private final OneWonConfirmProcessor processor;

	public IdempotencyResponse confirm(ServiceCode serviceCode, String verificationRef, String requestKey,
		OneWonConfirmRequest request) {
		Objects.requireNonNull(serviceCode, "호출 서비스가 필요합니다.");
		Objects.requireNonNull(request, "인증 확인 요청이 필요합니다.");

		String canonicalRef = canonicalReference(verificationRef);
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		// 엔티티를 미리 로딩하지 않고 필요한 ID만 조회한다.
		ConfirmationTarget target = verifications.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
				canonicalRef, clientService, request.externalMemberId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "인증 요청을 찾을 수 없습니다."));

		String candidateHmac = codeCrypto.fingerprint(canonicalRef, clientService, request.externalMemberId(),
			target.getAccountId(), request.code());

		// 이 HMAC은 인증 참조값·서비스·회원·계좌·번호를 모두 포함한다.
		// 따라서 확인 요청의 내용 지문으로도 사용할 수 있다.
		return idempotencyService.execute(clientService, OPERATION, requestKey, candidateHmac,
			ignoredRequestId -> processor.confirm(serviceCode, canonicalRef, request.externalMemberId(),
				target.getCustomerId(), target.getAccountId(), candidateHmac));
	}

	private String canonicalReference(String value) {
		if (value == null) {
			throw invalidReference();
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw invalidReference();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw invalidReference();
		}
	}

	private ResponseStatusException invalidReference() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증 참조값은 UUID 형식이어야 합니다.");
	}
}