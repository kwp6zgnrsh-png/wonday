package com.wonday.wonbankapi.salary.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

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
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository.SalaryGrantTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

@Service
public class SalaryPaymentProcessor {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final Clock clock;
	private final String bankCode;
	private final TransactionOutboxService outboxService;
	private final SalaryPaymentControlService controlService;

	public SalaryPaymentProcessor(BankCustomerRepository customers, ExternalMemberLinkRepository links,
		BankAccountRepository accounts, AccountAccessGrantRepository grants, BankTransactionRepository transactions,
		BankEntryRepository entries, TransactionOutboxService outboxService, Clock clock,
		@Value("${wonbank.account.bank-code}") String bankCode, SalaryPaymentControlService controlService) {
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
		this.clock = clock;
		this.bankCode = bankCode;
		this.controlService = controlService;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public SalaryPaymentResponse process(ServiceCode serviceCode, SalaryPaymentRequest request) {
		if (serviceCode != ServiceCode.FARM) {
			throw unauthorized();
		}

		Objects.requireNonNull(request, "급여 지급 요청이 필요합니다.");

		// 지급과 이전 시도 정리 API가 같은 제어 행을 먼저 잠근다.
		controlService.bindForPayment(request);

		VerificationTarget employerTarget = findMemberTarget(request.employerExternalMemberId());

		VerificationTarget workerTarget = findMemberTarget(request.workerExternalMemberId());

		if (Objects.equals(employerTarget.getCustomerId(), workerTarget.getCustomerId())) {
			throw rejected();
		}

		// 1. 두 고객을 ID 오름차순으로 잠근다.
		Map<Long, BankCustomer> lockedCustomers = lockPair(employerTarget.getCustomerId(), workerTarget.getCustomerId(),
			this::lockCustomer);

		BankCustomer employer = lockedCustomers.get(employerTarget.getCustomerId());
		BankCustomer worker = lockedCustomers.get(workerTarget.getCustomerId());

		// 2. 두 회원 연결을 ID 오름차순으로 잠근다.
		Map<Long, ExternalMemberLink> lockedLinks = lockPair(employerTarget.getId(), workerTarget.getId(), linkId -> {
			Long customerId = linkId.equals(employerTarget.getId()) ? employer.getId() : worker.getId();

			return links.findForGrantByIdAndCustomerId(linkId, customerId).orElseThrow(this::unauthorized);
		});

		ExternalMemberLink employerLink = lockedLinks.get(employerTarget.getId());
		ExternalMemberLink workerLink = lockedLinks.get(workerTarget.getId());

		validateLink(employerLink, employer.getId(), request.employerExternalMemberId());
		validateLink(workerLink, worker.getId(), request.workerExternalMemberId());

		SalaryGrantTarget employerGrantTarget = findGrantTarget(request.employerGrantRef(), employer.getId(),
			employerLink.getId());
		SalaryGrantTarget workerGrantTarget = findGrantTarget(request.workerGrantRef(), worker.getId(),
			workerLink.getId());

		Long sourceId = employerGrantTarget.getAccountId();
		Long destinationId = workerGrantTarget.getAccountId();

		if (sourceId.equals(destinationId)) {
			throw rejected();
		}

		// 3. 출금·입금 계좌를 ID 오름차순으로 잠근다.
		Map<Long, BankAccount> lockedAccounts = lockPair(sourceId, destinationId,
			accountId -> accounts.findForBalanceChangeById(accountId).orElseThrow(this::unauthorized));

		BankAccount source = lockedAccounts.get(sourceId);
		BankAccount destination = lockedAccounts.get(destinationId);

		if (!Objects.equals(source.getCustomerId(), employer.getId()) || !Objects.equals(destination.getCustomerId(),
			worker.getId())) {
			throw unauthorized();
		}

		// 4. 출금·수령 동의를 ID 오름차순으로 잠근다.
		Map<Long, AccountAccessGrant> lockedGrants = lockPair(employerGrantTarget.getId(), workerGrantTarget.getId(),
			grantId -> {
				boolean employerGrant = grantId.equals(employerGrantTarget.getId());

				String grantRef = employerGrant ? request.employerGrantRef() : request.workerGrantRef();

				Long customerId = employerGrant ? employer.getId() : worker.getId();

				return grants.findForPaymentByGrantRefAndCustomerId(grantRef, customerId)
					.orElseThrow(this::unauthorized);
			});

		AccountAccessGrant employerGrant = lockedGrants.get(employerGrantTarget.getId());
		AccountAccessGrant workerGrant = lockedGrants.get(workerGrantTarget.getId());

		validateGrant(employerGrant, employer, employerLink, source, Scope.SALARY_PAYMENT);
		validateGrant(workerGrant, worker, workerLink, destination, Scope.SALARY_RECEIVE);

		validateAccount(source);
		validateAccount(destination);

		if (source.getBalance() < request.amount()) {
			throw rejected();
		}

		if (request.amount() > Long.MAX_VALUE - destination.getBalance()) {
			throw rejected();
		}

		BankTransaction transaction = BankTransaction.requestSalaryPayment(request.workAssignmentId(), source.getId(),
			destination.getId(), employerGrant.getId(), workerGrant.getId(), request.amount(), employer.getName(),
			nowUtc());

		transaction = transactions.saveAndFlush(transaction);

		// INSERT 대기 중 두 동의 중 하나라도 만료됐으면 출금하지 않는다.
		LocalDateTime paymentTime = nowUtc();

		if (!employerGrant.isUsableAt(paymentTime) || !workerGrant.isUsableAt(paymentTime)) {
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
		return new SalaryPaymentResponse(request.workAssignmentId(), transaction.getTransactionRef(),
			source.getAccountRef(), destination.getAccountRef(), transaction.getAmount(), transaction.getCurrency(),
			completedAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private VerificationTarget findMemberTarget(String externalMemberId) {
		return links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, externalMemberId)
			.orElseThrow(this::unauthorized);
	}

	private BankCustomer lockCustomer(Long customerId) {
		BankCustomer customer = customers.findForAccountGrantById(customerId).orElseThrow(this::unauthorized);

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw unauthorized();
		}

		return customer;
	}

	private void validateLink(ExternalMemberLink link, Long customerId, String externalMemberId) {
		if (!link.isActive() || link.getServiceCode() != ServiceCode.FARM || !Objects.equals(link.getCustomerId(),
			customerId) || !externalMemberId.equals(link.getExternalMemberId())) {
			throw unauthorized();
		}
	}

	private SalaryGrantTarget findGrantTarget(String grantRef, Long customerId, Long linkId) {
		SalaryGrantTarget target = grants.findSalaryTargetByGrantRefAndCustomerId(grantRef, customerId)
			.orElseThrow(this::unauthorized);

		if (!Objects.equals(target.getLinkId(), linkId)) {
			throw unauthorized();
		}

		return target;
	}

	private void validateGrant(AccountAccessGrant grant, BankCustomer customer, ExternalMemberLink link,
		BankAccount account, Scope expectedScope) {
		if (!Objects.equals(grant.getCustomerId(), customer.getId()) || !Objects.equals(grant.getLinkId(), link.getId())
			|| !Objects.equals(grant.getAccountId(), account.getId()) || grant.getServiceCode() != ServiceCode.FARM
			|| grant.getScope() != expectedScope || !"v1".equals(grant.getConsentVersion()) || !grant.isUsableAt(
			nowUtc())) {
			throw unauthorized();
		}
	}

	private void validateAccount(BankAccount account) {
		if (account.getAccountType() != AccountType.CUSTOMER || account.getStatus() != AccountStatus.ACTIVE
			|| !"KRW".equals(account.getCurrency()) || !bankCode.equals(account.getBankCode())) {
			throw rejected();
		}
	}

	private <T> Map<Long, T> lockPair(Long firstId, Long secondId, Function<Long, T> loader) {
		if (firstId.equals(secondId)) {
			return Map.of(firstId, loader.apply(firstId));
		}

		Long lowerId = Math.min(firstId, secondId);
		Long higherId = Math.max(firstId, secondId);

		T lower = loader.apply(lowerId);
		T higher = loader.apply(higherId);

		return Map.of(lowerId, lower, higherId, higher);
	}

	private ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.FORBIDDEN, "급여 지급에 필요한 회원 연결과 계좌 동의를 확인할 수 없습니다.");
	}

	private ResponseStatusException rejected() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "급여 지급을 처리할 수 없습니다. 계좌와 출금 가능 잔액을 확인해 주세요.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}