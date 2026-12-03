package com.wonday.wonbankapi.onewon.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmError;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.CodeCheckResult;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class OneWonConfirmProcessor {

	private final BankCustomerRepository customers;
	private final OneWonVerificationRepository verifications;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final Clock clock;
	private final ObjectMapper objectMapper;

	@Transactional(propagation = Propagation.MANDATORY)
	public IdempotencyResponse confirm(ServiceCode serviceCode, String verificationRef, String externalMemberId,
		Long expectedCustomerId, Long expectedAccountId, String candidateHmac) {
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		BankCustomer customer = customers.findForAccountGrantById(expectedCustomerId).orElseThrow(this::notFound);

		OneWonVerification verification = verifications.findForConfirmationByVerificationRefAndClientServiceAndExternalMemberId(
			verificationRef, clientService, externalMemberId).orElseThrow(this::notFound);

		if (!verification.getCustomerId().equals(customer.getId()) || !verification.getAccountId()
			.equals(expectedAccountId)) {
			throw notFound();
		}

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			return failure(HttpStatus.FORBIDDEN, "CUSTOMER_UNAVAILABLE", "인증을 완료할 수 없는 고객 상태입니다.", 0);
		}

		CodeCheckResult checkResult = verification.checkCode(candidateHmac, nowUtc());

		if (checkResult != CodeCheckResult.MATCHED) {
			// 실패 횟수 증가나 만료·잠금 상태를 저장한다.
			verifications.saveAndFlush(verification);

			return failedCheck(verification, checkResult);
		}

		Optional<VerificationTarget> existingTarget = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			serviceCode, externalMemberId);

		ExternalMemberLink existingLink = null;

		if (existingTarget.isPresent()) {
			VerificationTarget target = existingTarget.get();

			if (!target.getCustomerId().equals(customer.getId())) {
				return failure(HttpStatus.CONFLICT, "EXTERNAL_MEMBER_ALREADY_LINKED", "이미 다른 고객에게 연결된 외부 회원입니다.", 0);
			}

			Optional<ExternalMemberLink> lockedLink = links.findForGrantByIdAndCustomerId(target.getId(),
				customer.getId());

			if (lockedLink.isEmpty()) {
				return linkChanged();
			}

			existingLink = lockedLink.get();

			if (!existingLink.isActive() || existingLink.getServiceCode() != serviceCode
				|| !existingLink.getExternalMemberId().equals(externalMemberId)) {
				return linkChanged();
			}
		}

		BankAccount account = accounts.findForBalanceChangeById(verification.getAccountId())
			.orElseThrow(this::notFound);

		if (!account.getCustomerId().equals(customer.getId())) {
			throw notFound();
		}

		// 다른 행의 잠금을 기다리는 동안 만료되었는지 다시 확인한다.
		LocalDateTime verifiedAt = nowUtc();

		if (verification.expireIfNecessary(verifiedAt)) {
			verifications.saveAndFlush(verification);
			return expired();
		}

		if (account.getStatus() != AccountStatus.ACTIVE || account.getAccountType() != AccountType.CUSTOMER
			|| !"KRW".equals(account.getCurrency())) {
			return failure(HttpStatus.CONFLICT, "ACCOUNT_UNAVAILABLE", "인증을 완료할 수 없는 계좌 상태입니다.", 0);
		}

		ExternalMemberLink completedLink = existingLink;

		if (completedLink == null) {
			completedLink = links.saveAndFlush(
				new ExternalMemberLink(customer.getId(), serviceCode, externalMemberId, verifiedAt));
		}

		verification.verify(candidateHmac, completedLink.getId(), verifiedAt);

		verifications.saveAndFlush(verification);

		OneWonConfirmResponse response = OneWonConfirmResponse.from(verification, account);

		return new IdempotencyResponse(HttpStatus.OK.value(), objectMapper.writeValueAsString(response));
	}

	private IdempotencyResponse failedCheck(OneWonVerification verification, CodeCheckResult result) {
		return switch (result) {
			case MISMATCH -> failure(HttpStatus.FORBIDDEN, "INVALID_VERIFICATION_CODE", "인증번호가 일치하지 않습니다.",
				verification.getMaxAttempts() - verification.getFailedAttempts());

			case LOCKED ->
				failure(HttpStatus.TOO_MANY_REQUESTS, "ONE_WON_ATTEMPTS_EXCEEDED", "인증번호 입력 가능 횟수를 초과했습니다.", 0);

			case EXPIRED -> expired();

			case ALREADY_VERIFIED -> failure(HttpStatus.CONFLICT, "ONE_WON_ALREADY_VERIFIED", "이미 완료된 인증입니다.", 0);

			case CANCELLED -> failure(HttpStatus.CONFLICT, "ONE_WON_CANCELLED", "취소된 인증입니다.", 0);

			case MATCHED -> throw new IllegalStateException("일치한 인증번호를 실패로 처리할 수 없습니다.");
		};
	}

	private IdempotencyResponse expired() {
		return failure(HttpStatus.GONE, "ONE_WON_EXPIRED", "인증 유효기간이 만료되었습니다.", 0);
	}

	private IdempotencyResponse linkChanged() {
		return failure(HttpStatus.CONFLICT, "MEMBER_LINK_CHANGED", "회원 연결 상태가 변경되었습니다. 다시 시도해 주세요.", 0);
	}

	private IdempotencyResponse failure(HttpStatus status, String code, String message, int remainingAttempts) {
		return new IdempotencyResponse(status.value(),
			objectMapper.writeValueAsString(new OneWonConfirmError(code, message, remainingAttempts)));
	}

	private ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "인증 요청을 찾을 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}