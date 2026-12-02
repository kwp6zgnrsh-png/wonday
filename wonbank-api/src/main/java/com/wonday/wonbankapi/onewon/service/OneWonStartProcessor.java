package com.wonday.wonbankapi.onewon.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.crypto.OneWonCodeCrypto;
import com.wonday.wonbankapi.onewon.dto.OneWonStartRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonStartResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class OneWonStartProcessor {

	private static final int MAX_ATTEMPTS = 5;
	private static final int EXPIRY_MINUTES = 5;

	private final BankCustomerRepository customers;
	private final BankAccountRepository accounts;
	private final ExternalMemberLinkRepository links;
	private final OneWonVerificationRepository verifications;
	private final OneWonCodeGenerator codeGenerator;
	private final OneWonCodeCrypto codeCrypto;
	private final OneWonTransferService transferService;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public OneWonStartResponse start(Long requestId, ServiceCode serviceCode, OneWonStartRequest request,
		IdentityType identityType, String identityHmac, String accountNumberHmac) {
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		BankCustomer customer = customers.findForMemberLinkByIdentityHmac(identityHmac).orElseThrow(this::notMatched);

		boolean matches = request.name().strip().equals(customer.getName())
			&& request.nationalityType() == customer.getNationalityType() && identityType == customer.getIdentityType()
			&& request.phone().equals(customer.getPhone());

		if (!matches) {
			throw notMatched();
		}

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "인증할 수 없는 고객 상태입니다.");
		}

		Optional<ExternalMemberLink> existingLink = links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			serviceCode, request.externalMemberId());

		if (existingLink.isPresent() && !existingLink.get().getCustomerId().equals(customer.getId())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 다른 고객에게 연결된 외부 회원입니다.");
		}

		TransferTarget target = accounts.findTargetByBankCodeAndAccountNumberHmacAndCustomerId(request.bankCode(),
			accountNumberHmac, customer.getId()).orElseThrow(this::notMatched);

		prepareForNewVerification(clientService, request.externalMemberId());

		String verificationRef = UUID.randomUUID().toString();
		String code = codeGenerator.generate();

		String codeHmac = codeCrypto.fingerprint(verificationRef, clientService, request.externalMemberId(),
			target.getId(), code);

		BankTransaction transaction = transferService.transfer(clientService, verificationRef, customer.getId(),
			target.getId(), "원뱅킹" + code);

		// 입금이 완료된 뒤부터 인증 유효기간을 계산한다.
		LocalDateTime createdAt = nowUtc();

		OneWonVerification verification = new OneWonVerification(verificationRef, requestId, clientService,
			request.externalMemberId(), customer.getId(), target.getId(), transaction.getId(), codeHmac, MAX_ATTEMPTS,
			createdAt, createdAt.plusMinutes(EXPIRY_MINUTES));

		verifications.saveAndFlush(verification);

		return OneWonStartResponse.from(verification);
	}

	private void prepareForNewVerification(ClientService clientService, String externalMemberId) {
		Optional<OneWonVerification> pending = verifications.findForCreationByClientServiceAndExternalMemberIdAndStatus(
			clientService, externalMemberId, Status.PENDING);

		if (pending.isEmpty()) {
			return;
		}

		OneWonVerification existing = pending.get();

		if (!existing.expireIfNecessary(nowUtc())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "아직 진행 중인 1원 인증이 있습니다.");
		}

		// 새 인증 INSERT 전에 기존 PENDING 유일성 제약을 해제한다.
		verifications.saveAndFlush(existing);
	}

	private ResponseStatusException notMatched() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "회원 정보와 일치하는 인증 대상 계좌를 찾을 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}