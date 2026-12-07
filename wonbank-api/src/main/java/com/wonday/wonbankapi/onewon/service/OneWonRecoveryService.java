package com.wonday.wonbankapi.onewon.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmResponse;
import com.wonday.wonbankapi.onewon.dto.OneWonRecoveryResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository.ConfirmationTarget;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class OneWonRecoveryService {
	private final BankCustomerRepository customers;
	private final OneWonVerificationRepository verifications;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public OneWonRecoveryResponse recover(ServiceCode service, String verificationRef, String externalMemberId) {
		if (service == null || verificationRef == null || externalMemberId == null
			|| !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증 복구 요청을 확인해 주세요.");
		}
		String reference;
		try {
			reference = UUID.fromString(verificationRef).toString();
			if (!reference.equalsIgnoreCase(verificationRef)) throw new IllegalArgumentException();
		} catch (IllegalArgumentException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "인증 참조값을 확인해 주세요.");
		}
		ClientService clientService = ClientService.valueOf(service.name());
		ConfirmationTarget target = verifications.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
			reference, clientService, externalMemberId).orElseThrow(this::notFound);
		// 확인·시작 경로와 동일하게 고객을 먼저 잠근다.
		BankCustomer customer = customers.findForAccountGrantById(target.getCustomerId()).orElseThrow(this::notFound);
		entityManager.refresh(customer);
		OneWonVerification verification = verifications
			.findForConfirmationByVerificationRefAndClientServiceAndExternalMemberId(reference, clientService, externalMemberId)
			.orElseThrow(this::notFound);
		entityManager.refresh(verification);
		if (!verification.getCustomerId().equals(customer.getId())
			|| !verification.getAccountId().equals(target.getAccountId())) throw notFound();

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		verification.expireIfNecessary(now);
		OneWonConfirmResponse confirmation = null;
		if (verification.getStatus() == Status.VERIFIED) {
			ExternalMemberLink link = links.findForGrantByIdAndCustomerId(verification.getLinkId(), customer.getId())
				.orElseThrow(this::linkChanged);
			entityManager.refresh(link);
			if (!link.isActive() || link.getServiceCode() != service
				|| !externalMemberId.equals(link.getExternalMemberId())) throw linkChanged();
			BankAccount account = accounts.findById(verification.getAccountId()).orElseThrow(this::notFound);
			confirmation = OneWonConfirmResponse.from(verification, account);
		}
		verifications.flush();
		return new OneWonRecoveryResponse(reference, verification.getStatus(), verification.getExpiresAt()
			.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)), confirmation);
	}

	private ResponseStatusException notFound() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "본 서비스와 회원의 인증 요청을 찾을 수 없습니다.");
	}
	private ResponseStatusException linkChanged() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "기존 회원 연결이 변경되어 인증 결과를 복구할 수 없습니다.");
	}
}
