package com.wonday.wonbankapi.accountverification.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationResponse;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;
import com.wonday.wonbankapi.accountverification.repository.AccountVerificationRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountVerificationProcessor {

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final AccountVerificationRepository verifications;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public AccountVerificationResponse verify(Long requestId, ServiceCode serviceCode,
		AccountVerificationRequest request) {
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		Optional<VerificationTarget> targetOptional = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			serviceCode, request.externalMemberId());

		if (targetOptional.isEmpty()) {
			return unauthorized(requestId, clientService);
		}

		VerificationTarget target = targetOptional.get();

		// 동의 생성·철회와 동일하게 고객을 먼저 잠근다.
		Optional<BankCustomer> customerOptional = customers.findForAccountGrantById(target.getCustomerId());

		if (customerOptional.isEmpty()) {
			return unauthorized(requestId, clientService);
		}

		BankCustomer customer = customerOptional.get();

		Optional<ExternalMemberLink> linkOptional = links.findForGrantByIdAndCustomerId(target.getId(),
			customer.getId());

		if (linkOptional.isEmpty()) {
			return unauthorized(requestId, clientService);
		}

		ExternalMemberLink link = linkOptional.get();

		if (!link.isActive() || link.getServiceCode() != serviceCode || !link.getExternalMemberId()
			.equals(request.externalMemberId())) {
			return unauthorized(requestId, clientService);
		}

		Optional<BankAccount> accountOptional = accounts.findForGrantByAccountRefAndCustomerId(request.accountRef(),
			customer.getId());

		if (accountOptional.isEmpty()) {
			return unauthorized(requestId, clientService);
		}

		BankAccount account = accountOptional.get();

		Optional<AccountAccessGrant> grantOptional = grants.findForVerificationByGrantRefAndCustomerId(
			request.grantRef(), customer.getId());

		if (grantOptional.isEmpty()) {
			return unauthorized(requestId, clientService);
		}

		AccountAccessGrant grant = grantOptional.get();
		LocalDateTime checkedAt = nowUtc();

		if (!grant.getLinkId().equals(link.getId()) || !grant.getAccountId().equals(account.getId())
			|| grant.getServiceCode() != serviceCode || grant.getScope() != Scope.ACCOUNT_VERIFY || !"v1".equals(
			grant.getConsentVersion()) || !grant.isUsableAt(checkedAt)) {
			return unauthorized(requestId, clientService);
		}

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL
			|| account.getStatus() != AccountStatus.ACTIVE) {
			return rejected(requestId, clientService, Result.INACTIVE, "RESOURCE_INACTIVE");
		}

		AccountVerification verification = AccountVerification.verified(requestId, clientService, grant.getId(),
			account.getId(), account.getBankCode(), checkedAt);

		verifications.saveAndFlush(verification);

		return AccountVerificationResponse.from(verification, account.getAccountRef());
	}

	private AccountVerificationResponse unauthorized(Long requestId, ClientService clientService) {
		return rejected(requestId, clientService, Result.NOT_AUTHORIZED, "ACCOUNT_VERIFICATION_NOT_AUTHORIZED");
	}

	private AccountVerificationResponse rejected(Long requestId, ClientService clientService, Result result,
		String failureCode) {
		AccountVerification verification = AccountVerification.rejected(requestId, clientService, result, failureCode,
			nowUtc());

		verifications.saveAndFlush(verification);

		return AccountVerificationResponse.from(verification, null);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}