package com.wonday.wonbankapi.salary.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResolutionResponse;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;
import com.wonday.wonbankapi.salary.entity.SalaryPaymentControl;
import com.wonday.wonbankapi.salary.repository.SalaryPaymentControlRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class SalaryPaymentResolutionService {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final SalaryPaymentControlService controlService;
	private final SalaryPaymentControlRepository controls;
	private final BankTransactionRepository transactions;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final ExternalMemberLinkRepository links;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public SalaryPaymentResolutionResponse resolve(ServiceCode serviceCode, SalaryPaymentRequest request) {
		if (serviceCode != ServiceCode.FARM) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "농업 서버만 급여 지급 시도를 정리할 수 있습니다.");
		}

		Objects.requireNonNull(request, "기존 급여 지급 요청이 필요합니다.");

		// 실제 지급과 동일한 제어 행을 먼저 잠근다.
		SalaryPaymentControl control = controlService.lock(request);

		if (request.attemptNumber() > control.getAttemptNumber()) {
			throw conflict("아직 허용하지 않은 지급 시도입니다.");
		}

		Optional<BankTransaction> found = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
			ClientService.FARM, TransactionType.SALARY, request.businessReference());

		if (found.isPresent()) {
			BankTransaction transaction = found.orElseThrow();
			entityManager.refresh(transaction);

			if (transaction.getStatus() != Status.SUCCEEDED) {
				throw conflict("기존 급여 거래의 결과를 먼저 확인해야 합니다.");
			}

			return SalaryPaymentResolutionResponse.paid(request, existingPayment(request, transaction));
		}

		long nextAttemptNumber;

		try {
			nextAttemptNumber = Math.incrementExact(request.attemptNumber());
		} catch (ArithmeticException exception) {
			throw conflict("지급 시도 번호를 더 증가시킬 수 없습니다.");
		}

		if (control.getAttemptNumber() > nextAttemptNumber) {
			throw conflict("더 새로운 지급 시도가 있습니다.");
		}

		try {
			control.blockAttemptAndAdvance(request.attemptNumber(), request.employerExternalMemberId(),
				request.workerExternalMemberId(), request.amount(), request.employerGrantRef(),
				request.workerGrantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict("정리할 기존 지급 시도 정보가 다릅니다.");
		}

		controls.flush();

		// 이 트랜잭션의 커밋 후 이전 번호의 지급 요청은 차단된다.
		return SalaryPaymentResolutionResponse.retryAllowed(request, nextAttemptNumber);
	}

	private SalaryPaymentResponse existingPayment(SalaryPaymentRequest request, BankTransaction transaction) {
		if (transaction.getAmount() != request.amount() || !"KRW".equals(transaction.getCurrency())
			|| transaction.getCompletedAt() == null) {
			throw conflict("기존 성공 거래의 금액 또는 완료 정보가 다릅니다.");
		}

		Long sourceId = transaction.getSourceAccountId();
		Long destinationId = transaction.getDestinationAccountId();

		if (sourceId == null || destinationId == null || sourceId.equals(destinationId)) {
			throw conflict("기존 성공 거래의 계좌 정보가 올바르지 않습니다.");
		}

		AccountAccessGrant employerGrant = validateParty(transaction.getDebitGrantId(),
			request.employerExternalMemberId(), Scope.SALARY_PAYMENT, sourceId);

		AccountAccessGrant workerGrant = validateParty(transaction.getCreditGrantId(), request.workerExternalMemberId(),
			Scope.SALARY_RECEIVE, destinationId);

		if (Objects.equals(employerGrant.getCustomerId(), workerGrant.getCustomerId())) {
			throw conflict("기존 급여 거래의 지급 당사자가 올바르지 않습니다.");
		}

		Map<Long, String> accountRefs = accounts.findByIdIn(List.of(sourceId, destinationId))
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		String employerAccountRef = accountRefs.get(sourceId);
		String workerAccountRef = accountRefs.get(destinationId);

		if (employerAccountRef == null || workerAccountRef == null) {
			throw conflict("기존 성공 거래의 계좌 참조값이 없습니다.");
		}

		return new SalaryPaymentResponse(request.workAssignmentId(), transaction.getTransactionRef(),
			employerAccountRef, workerAccountRef, transaction.getAmount(), transaction.getCurrency(),
			transaction.getCompletedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private AccountAccessGrant validateParty(Long grantId, String externalMemberId, Scope expectedScope,
		Long expectedAccountId) {
		if (grantId == null) {
			throw conflict("기존 성공 거래의 동의 근거가 없습니다.");
		}

		AccountAccessGrant grant = grants.findById(grantId).orElseThrow(() -> conflict("기존 성공 거래의 동의를 찾을 수 없습니다."));

		entityManager.refresh(grant);

		ExternalMemberLink link = links.findById(grant.getLinkId())
			.orElseThrow(() -> conflict("기존 성공 거래의 회원 연결이 없습니다."));

		entityManager.refresh(link);

		if (grant.getServiceCode() != ServiceCode.FARM || grant.getScope() != expectedScope
			|| link.getServiceCode() != ServiceCode.FARM || !link.getExternalMemberId().equals(externalMemberId)
			|| !Objects.equals(link.getCustomerId(), grant.getCustomerId()) || !Objects.equals(grant.getAccountId(),
			expectedAccountId)) {
			throw conflict("기존 성공 거래의 지급 당사자 정보가 다릅니다.");
		}

		// 과거 성공 결과 조회에는 현재 철회·만료 여부를 적용하지 않는다.
		return grant;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}

	private ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}
}