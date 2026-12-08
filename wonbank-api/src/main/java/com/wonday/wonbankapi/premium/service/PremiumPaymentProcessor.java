package com.wonday.wonbankapi.premium.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.honey.HoneyWallet;
import com.wonday.wonbankapi.honey.HoneyWalletRepository;
import com.wonday.wonbankapi.honey.HoneyEntry;
import com.wonday.wonbankapi.honey.HoneyEntryRepository;
import com.wonday.wonbankapi.honey.HoneySettlementSettings;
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
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.exception.PremiumPaymentBalanceException;
import com.wonday.wonbankapi.premium.exception.PremiumPaymentBalanceException.Asset;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@Service
public class PremiumPaymentProcessor {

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
	private final PremiumPaymentControlService controls;
	private final HoneyWalletRepository wallets;
	private final HoneyEntryRepository honeyEntries;
	private final HoneySettlementSettings honeySettings;

	public PremiumPaymentProcessor(BankCustomerRepository customers, ExternalMemberLinkRepository links,
		BankAccountRepository accounts, AccountAccessGrantRepository grants, BankTransactionRepository transactions,
		BankEntryRepository entries, TransactionOutboxService outboxService, InsurerAccountSettings insurerSettings,
		Clock clock, @Value("${wonbank.account.bank-code}") String bankCode, PremiumPaymentControlService controls,
		HoneyWalletRepository wallets, HoneyEntryRepository honeyEntries, HoneySettlementSettings honeySettings) {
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
		this.controls = controls;
		this.wallets = wallets;
		this.honeyEntries = honeyEntries;
		this.honeySettings = honeySettings;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public PremiumPaymentResponse process(ServiceCode serviceCode, PremiumPaymentRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw unauthorized();
		}

		Objects.requireNonNull(request, "보험료 수납 요청이 필요합니다.");

		// 회차별 제어 행을 잠근 뒤, 동의 생성·철회와 동일하게 고객부터 잠근다.
		controls.bindForPayment(request);

		VerificationTarget memberTarget = links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			ServiceCode.INSURANCE, request.externalMemberId()).orElseThrow(this::unauthorized);

		// 동의 생성·철회와 동일하게 사용자 고객부터 잠근다.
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

		// 엔티티 전체를 읽지 않고 출금 계좌 ID만 조회한다.
		PaymentTarget paymentTarget = grants.findPaymentTargetByGrantRefAndCustomerId(request.grantRef(),
			customer.getId()).orElseThrow(this::unauthorized);

		if (!Objects.equals(paymentTarget.getLinkId(), link.getId())) {
			throw unauthorized();
		}

		String insurerAccountRef = insurerSettings.requireOperatingAccountRef();

		TransferTarget insurerTarget = accounts.findTargetByAccountRef(insurerAccountRef)
			.orElseThrow(this::unavailable);

		Long sourceId = paymentTarget.getAccountId();
		Long destinationId = insurerTarget.getId();

		if (sourceId.equals(destinationId)) {
			throw rejected();
		}

		HoneyWallet wallet = null;
		Long fundingId = null;
		if (request.honeyAmount() > 0) {
			// 고객 잠금 → 지갑 잠금 → 전체 계좌 ID 오름차순. 다른 회차의 지갑 차감도 직렬화한다.
			wallet = wallets.findForUpdate(customer.getId()).orElseThrow(() -> new PremiumPaymentBalanceException(Asset.HONEY));
			fundingId = accounts.findTargetByAccountRef(honeySettings.requireFundingAccountRef())
				.orElseThrow(this::unavailable).getId();
			if (fundingId.equals(sourceId) || fundingId.equals(destinationId)) throw unavailable();
		}

		List<Long> ids = new ArrayList<>(List.of(sourceId, destinationId));
		if (fundingId != null) ids.add(fundingId);
		ids.sort(Long::compareTo);
		Map<Long, BankAccount> locked = new HashMap<>();
		for (Long id : ids) {
			locked.put(id, id.equals(sourceId) ? lockSource(id) : lockDestination(id));
		}
		BankAccount source = locked.get(sourceId);
		BankAccount destination = locked.get(destinationId);
		BankAccount funding = fundingId == null ? null : locked.get(fundingId);

		if (!Objects.equals(source.getCustomerId(), customer.getId())) {
			throw unauthorized();
		}

		AccountAccessGrant grant = grants.findForPaymentByGrantRefAndCustomerId(request.grantRef(), customer.getId())
			.orElseThrow(this::unauthorized);

		validateGrant(grant, customer, link, source);
		validateSource(source);
		validateDestination(destination);

		if (funding != null) {
			validateFunding(funding);
			if (wallet.getBalance() < request.honeyAmount()) throw new PremiumPaymentBalanceException(Asset.HONEY);
			if (funding.getBalance() < request.honeyAmount()) throw new PremiumPaymentBalanceException(Asset.FUNDING);
		}

		if (source.getBalance() < request.cashAmount()) {
			throw new PremiumPaymentBalanceException(Asset.CASH);
		}

		if (request.amount() > Long.MAX_VALUE - destination.getBalance()) {
			throw rejected();
		}

		BankTransaction transaction = BankTransaction.requestPremiumPayment(request.contractId(),
			request.installmentNumber(), source.getId(), destination.getId(), grant.getId(), request.amount(),
			customer.getName(), nowUtc());

		if (funding != null) transaction.useHoney(request.honeyAmount(), fundingId);

		transaction = transactions.saveAndFlush(transaction);

		// INSERT가 대기하는 동안 만료됐을 가능성도 다시 확인한다.
		if (!grant.isUsableAt(nowUtc())) {
			throw unauthorized();
		}

		if (request.cashAmount() > 0) source.debit(request.cashAmount());
		if (funding != null) {
			funding.debit(request.honeyAmount());
			wallet.debit(request.honeyAmount());
			honeyEntries.saveAndFlush(HoneyEntry.premiumPayment(wallet, request.businessReference(),
				request.honeyAmount(), nowUtc()));
		}
		destination.credit(request.amount());

		transaction.succeed(nowUtc());

		transactions.saveAndFlush(transaction);

		LocalDateTime completedAt = transaction.getCompletedAt();

		List<BankEntry> ledger = new ArrayList<>();
		if (request.cashAmount() > 0) ledger.add(BankEntry.debit(transaction, completedAt));
		ledger.add(BankEntry.credit(transaction, completedAt));
		if (funding != null) ledger.add(BankEntry.honeyFundingDebit(transaction, completedAt));
		entries.saveAllAndFlush(ledger);

		// 지급 거래와 같은 트랜잭션에 성공 이벤트를 저장한다.
		outboxService.recordSucceeded(transaction);
		return new PremiumPaymentResponse(request.contractId(), request.installmentNumber(),
			transaction.getTransactionRef(), source.getAccountRef(), destination.getAccountRef(),
			transaction.getAmount(), transaction.getCurrency(),
			completedAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET), transaction.getHoneyAmount());
	}

	private void validateGrant(AccountAccessGrant grant, BankCustomer customer, ExternalMemberLink link,
		BankAccount source) {
		if (!Objects.equals(grant.getCustomerId(), customer.getId()) || !Objects.equals(grant.getLinkId(), link.getId())
			|| !Objects.equals(grant.getAccountId(), source.getId()) || grant.getServiceCode() != ServiceCode.INSURANCE
			|| grant.getScope() != Scope.PREMIUM_PAYMENT || !"v1".equals(grant.getConsentVersion())
			|| !grant.isUsableAt(nowUtc())) {
			throw unauthorized();
		}
	}

	private void validateSource(BankAccount source) {
		if (source.getAccountType() != AccountType.CUSTOMER || source.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(source.getCurrency()) || !bankCode.equals(source.getBankCode())) {
			throw rejected();
		}
	}

	private void validateDestination(BankAccount destination) {
		if (destination.getAccountType() != AccountType.INSURER_OPERATING
			|| destination.getStatus() != AccountStatus.ACTIVE || !"KRW".equals(destination.getCurrency())
			|| !bankCode.equals(destination.getBankCode())) {
			throw unavailable();
		}

		BankCustomer owner = customers.findById(destination.getCustomerId()).orElseThrow(this::unavailable);

		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE) {
			throw unavailable();
		}
	}

	private void validateFunding(BankAccount funding) {
		if (funding.getAccountType() != AccountType.REWARD_POOL || funding.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(funding.getCurrency()) || !bankCode.equals(funding.getBankCode())) throw unavailable();
		BankCustomer owner = customers.findById(funding.getCustomerId()).orElseThrow(this::unavailable);
		if (owner.getCustomerType() != CustomerType.CORPORATE || owner.getStatus() != CustomerStatus.ACTIVE)
			throw unavailable();
	}

	private BankAccount lockSource(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(this::unauthorized);
	}

	private BankAccount lockDestination(Long accountId) {
		return accounts.findForBalanceChangeById(accountId).orElseThrow(this::unavailable);
	}

	private ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.FORBIDDEN, "보험료 출금 권한을 확인할 수 없습니다.");
	}

	private ResponseStatusException rejected() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "보험료 수납을 처리할 수 없습니다. 계좌와 출금 가능 잔액을 확인해 주세요.");
	}

	private ResponseStatusException unavailable() {
		return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "현재 보험사 공용 계좌를 사용할 수 없습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}