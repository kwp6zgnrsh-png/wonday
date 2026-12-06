package com.wonday.wonbankapi.payout.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository.PaymentTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResponse;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@Service
public class ClaimPayoutProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final InsurerAccountSettings insurerSettings;
	private final Clock clock;
	private final String bankCode;
	private final TransactionOutboxService outboxService;
	private final ClaimPayoutControlService controlService;

	public ClaimPayoutProcessor(BankCustomerRepository customers, ExternalMemberLinkRepository links,
		BankAccountRepository accounts, AccountAccessGrantRepository grants, BankTransactionRepository transactions,
		BankEntryRepository entries, TransactionOutboxService outboxService, InsurerAccountSettings insurerSettings,
		Clock clock, @Value("${wonbank.account.bank-code}") String bankCode, ClaimPayoutControlService controlService) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}")) {
			throw new IllegalStateException("원뱅킹 은행 코드는 숫자 3자리여야 합니다.");
		}

		this.customers = customers;
		this.links = links;
		this.accounts = accounts;
		this.grants = grants;
		this.transactions = transactions;
		this.entries = entries;
		this.outboxService = outboxService;
		this.insurerSettings = insurerSettings;
		this.clock = clock;
		this.bankCode = bankCode;
		this.controlService = controlService;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public ClaimPayoutResponse process(ServiceCode serviceCode, ClaimPayoutRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw unauthorized();
		}

		Objects.requireNonNull(request, "보험금 지급 요청이 필요합니다.");

		// 고객·계좌·동의 검사 전에 제어 행부터 잠근다.
		// 이후 추가할 정리 API도 같은 행을 먼저 잠근다.
		controlService.bindForPayment(request);

		VerificationTarget memberTarget = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			ServiceCode.INSURANCE, request.externalMemberId()).orElseThrow(this::unauthorized);

		// 보험료 수납·동의 생성·철회와 동일하게 사용자 고객부터 잠근다.
		BankCustomer customer = customers.findForAccountGrantById(memberTarget.getCustomerId())
			.orElseThrow(this::unauthorized);

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw unauthorized();
		}

		ExternalMemberLink link = links.findForGrantByIdAndCustomerId(memberTarget.getId(), customer.getId())
			.orElseThrow(this::unauthorized);

		if (!link.isActive() || link.getServiceCode() != ServiceCode.INSURANCE || !request.externalMemberId()
			.equals(link.getExternalMemberId())) {
			throw unauthorized();
		}

		PaymentTarget paymentTarget = grants.findPaymentTargetByGrantRefAndCustomerId(request.grantRef(),
			customer.getId()).orElseThrow(this::unauthorized);

		if (!Objects.equals(paymentTarget.getLinkId(), link.getId())) {
			throw unauthorized();
		}

		String insurerAccountRef = insurerSettings.requireOperatingAccountRef();

		TransferTarget insurerTarget = accounts.findTargetByAccountRef(insurerAccountRef)
			.orElseThrow(this::unavailable);

		Long sourceId = insurerTarget.getId();
		Long destinationId = paymentTarget.getAccountId();

		if (sourceId.equals(destinationId)) {
			throw rejected();
		}

		BankAccount source;
		BankAccount destination;

		// 送金 방향과 관계없이 계좌 ID 오름차순으로 잠근다.
		if (sourceId < destinationId) {
			source = lockSource(sourceId);
			destination = lockDestination(destinationId);
		} else {
			destination = lockDestination(destinationId);
			source = lockSource(sourceId);
		}

		if (!Objects.equals(destination.getCustomerId(), customer.getId())) {
			throw unauthorized();
		}

		AccountAccessGrant grant = grants.findForPaymentByGrantRefAndCustomerId(request.grantRef(), customer.getId())
			.orElseThrow(this::unauthorized);

		validateGrant(grant, customer, link, destination);

		BankCustomer insurer = requireInsurer(source);
		validateDestination(destination);

		if (source.getBalance() < request.amount()) {
			throw rejected();
		}

		if (request.amount() > Long.MAX_VALUE - destination.getBalance()) {
			throw rejected();
		}

		BankTransaction transaction = BankTransaction.requestClaimPayout(request.payoutId(), source.getId(),
			destination.getId(), grant.getId(), request.amount(), insurer.getName(), nowUtc());

		transaction = transactions.saveAndFlush(transaction);

		// 거래 INSERT 대기 중 수령 동의가 만료됐는지 다시 확인한다.
		if (!grant.isUsableAt(nowUtc())) {
			throw unauthorized();
		}

		source.debit(request.amount());
		destination.credit(request.amount());

		transaction.succeed(nowUtc());

		transactions.saveAndFlush(transaction);

		LocalDateTime completedAt = transaction.getCompletedAt();

		entries.saveAllAndFlush(
			List.of(BankEntry.debit(transaction, completedAt), BankEntry.credit(transaction, completedAt)));

		// 지급 거래와 같은 트랜잭션에 성공 이벤트를 저장한다.
		outboxService.recordSucceeded(transaction);
		return new ClaimPayoutResponse(request.payoutId(), transaction.getTransactionRef(), source.getAccountRef(),
			destination.getAccountRef(), transaction.getAmount(), transaction.getCurrency(),
			completedAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private void validateGrant(AccountAccessGrant grant, BankCustomer customer, ExternalMemberLink link,
		BankAccount destination) {
		if (!Objects.equals(grant.getCustomerId(), customer.getId()) || !Objects.equals(grant.getLinkId(), link.getId())
			|| !Objects.equals(grant.getAccountId(), destination.getId())
			|| grant.getServiceCode() != ServiceCode.INSURANCE || grant.getScope() != Scope.PAYOUT_RECEIVE
			|| !"v1".equals(grant.getConsentVersion()) || !grant.isUsableAt(nowUtc())) {
			throw unauthorized();
		}
	}

	private BankCustomer requireInsurer(BankAccount source) {
		if (source.getAccountType() != AccountType.INSURER_OPERATING || source.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(source.getCurrency()) || !bankCode.equals(source.getBankCode())) {
			throw unavailable();
		}

		BankCustomer owner = customers.findById(source.getCustomerId()).orElseThrow(this::unavailable);

		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw unavailable();
		}

		return owner;
	}

	private void validateDestination(BankAccount destination) {
		if (destination.getAccountType() != AccountType.CUSTOMER || destination.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(destination.getCurrency()) || !bankCode.equals(destination.getBankCode())) {
			throw rejected();
		}
	}

	private BankAccount lockSource(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(this::unavailable);
	}

	private BankAccount lockDestination(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(this::unauthorized);
	}

	private ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.FORBIDDEN, "보험금 수령 권한을 확인할 수 없습니다.");
	}

	private ResponseStatusException rejected() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "보험금 지급을 처리할 수 없습니다. 계좌 상태와 지급 가능 잔액을 확인해 주세요.");
	}

	private ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "현재 보험사 공용 계좌를 사용할 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}