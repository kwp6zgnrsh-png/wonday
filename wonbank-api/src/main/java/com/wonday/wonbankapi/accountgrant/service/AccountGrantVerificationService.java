package com.wonday.wonbankapi.accountgrant.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountGrantVerificationService {

	private static final String CONSENT_VERSION = "v1";

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public AccountGrantVerificationResponse verify(ServiceCode serviceCode, AccountGrantVerificationRequest request) {
		if (serviceCode != ServiceCode.FARM && serviceCode != ServiceCode.INSURANCE) {

			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "허용되지 않은 호출 서비스입니다.");
		}

		validateRequest(serviceCode, request);

		// 아래 기존 코드는 유지
		String accountRef = UUID.fromString(request.accountRef()).toString();
		String grantRef = UUID.fromString(request.grantRef()).toString();

		VerificationTarget target = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(serviceCode,
			request.externalMemberId()).orElseThrow(this::notAuthorized);

		// 기존 동의 생성·철회와 동일하게 고객부터 잠근다.
		BankCustomer customer = customers.findForAccountGrantById(target.getCustomerId())
			.orElseThrow(this::notAuthorized);

		// 영속성 컨텍스트에 이전 값이 남아 있어도 DB 상태를 다시 읽는다.
		entityManager.refresh(customer, LockModeType.PESSIMISTIC_WRITE);

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw notAuthorized();
		}

		ExternalMemberLink link = links.findForGrantByIdAndCustomerId(target.getId(), customer.getId())
			.orElseThrow(this::notAuthorized);

		entityManager.refresh(link, LockModeType.PESSIMISTIC_WRITE);

		if (!link.isActive() || link.getServiceCode() != serviceCode || !link.getExternalMemberId()
			.equals(request.externalMemberId())) {

			throw notAuthorized();
		}

		BankAccount account = accounts.findForGrantByAccountRefAndCustomerId(accountRef, customer.getId())
			.orElseThrow(this::notAuthorized);

		entityManager.refresh(account, LockModeType.PESSIMISTIC_WRITE);

		if (account.getStatus() != AccountStatus.ACTIVE || account.getAccountType() != AccountType.CUSTOMER
			|| !"KRW".equals(account.getCurrency())) {
			throw notAuthorized();
		}

		AccountAccessGrant grant = grants.findForVerificationByGrantRefAndCustomerId(grantRef, customer.getId())
			.orElseThrow(this::notAuthorized);

		entityManager.refresh(grant, LockModeType.PESSIMISTIC_WRITE);

		LocalDateTime checkedAtUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)
			.truncatedTo(ChronoUnit.MICROS);

		if (!grant.getCustomerId().equals(customer.getId()) || !grant.getLinkId().equals(link.getId())
			|| !grant.getAccountId().equals(account.getId()) || grant.getServiceCode() != serviceCode
			|| grant.getScope() != request.scope() || !CONSENT_VERSION.equals(grant.getConsentVersion())
			|| !grant.isUsableAt(checkedAtUtc)) {

			throw notAuthorized();
		}
		OffsetDateTime expiresAt = grant.getExpiresAt() == null ? null : toKoreaTime(grant.getExpiresAt());

		return new AccountGrantVerificationResponse(link.getId(), link.getExternalMemberId(), customer.getCustomerRef(),
			account.getAccountRef(), grant.getGrantRef(), grant.getScope(), grant.getConsentVersion(), expiresAt,
			toKoreaTime(checkedAtUtc));
	}

	private void validateRequest(ServiceCode serviceCode, AccountGrantVerificationRequest request) {
		if (request == null) {
			throw invalidRequest();
		}

		boolean allowedScope = switch (serviceCode) {
			case FARM -> request.scope() == Scope.SALARY_PAYMENT || request.scope() == Scope.SALARY_RECEIVE;

			case INSURANCE -> request.scope() == Scope.PREMIUM_PAYMENT || request.scope() == Scope.PAYOUT_RECEIVE;
		};

		if (!allowedScope) {
			throw invalidRequest();
		}

		try {
			long memberId = Long.parseLong(request.externalMemberId());

			if (memberId <= 0 || !Long.toString(memberId).equals(request.externalMemberId())) {

				throw invalidRequest();
			}

			requireCanonicalUuid(request.accountRef());
			requireCanonicalUuid(request.grantRef());
		} catch (IllegalArgumentException exception) {
			throw invalidRequest();
		}
	}

	private void requireCanonicalUuid(String value) {
		if (value == null || !UUID.fromString(value).toString().equalsIgnoreCase(value)) {
			throw invalidRequest();
		}
	}

	private OffsetDateTime toKoreaTime(LocalDateTime utc) {
		return utc.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET);
	}

	private ResponseStatusException invalidRequest() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "계좌 동의 검증 요청을 확인해 주세요.");
	}

	private ResponseStatusException notAuthorized() {
		return new ResponseStatusException(HttpStatus.FORBIDDEN, "사용 가능한 계좌 동의를 확인할 수 없습니다.");
	}
}