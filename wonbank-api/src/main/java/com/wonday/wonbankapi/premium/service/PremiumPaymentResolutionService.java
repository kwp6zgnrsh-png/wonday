package com.wonday.wonbankapi.premium.service;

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
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResolutionResponse;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;
import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PremiumPaymentResolutionService {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final PremiumPaymentControlService controlService;
	private final PremiumPaymentControlRepository controls;
	private final BankTransactionRepository transactions;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final ExternalMemberLinkRepository links;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public PremiumPaymentResolutionResponse resolve(ServiceCode serviceCode, PremiumPaymentRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험료 출금 시도를 정리할 수 있습니다.");
		}

		Objects.requireNonNull(request, "기존 보험료 출금 요청이 필요합니다.");

		// 실제 출금 처리와 같은 제어 행을 잠근다.
		// 출금이 먼저 실행 중이면 그 트랜잭션의 종료를 기다린다.
		PremiumPaymentControl control = controlService.lock(request);

		if (request.attemptNumber() > control.getAttemptNumber()) {
			throw conflict("아직 허용하지 않은 출금 시도입니다.");
		}

		Optional<BankTransaction> found = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
			ClientService.INSURANCE, TransactionType.PREMIUM, request.businessReference());

		if (found.isPresent()) {
			BankTransaction transaction = found.get();

			// 요청 영속성 컨텍스트에 남은 이전 값을 사용하지 않는다.
			entityManager.refresh(transaction);

			if (transaction.getStatus() != Status.SUCCEEDED) {
				throw conflict("기존 금융거래의 결과를 먼저 확인해야 합니다.");
			}

			return PremiumPaymentResolutionResponse.paid(request, existingPayment(request, transaction));
		}

		long nextAttemptNumber;

		try {
			nextAttemptNumber = Math.incrementExact(request.attemptNumber());
		} catch (ArithmeticException exception) {
			throw conflict("더 이상 출금 시도 번호를 증가시킬 수 없습니다.");
		}

		if (control.getAttemptNumber() > nextAttemptNumber) {
			throw conflict("더 새로운 출금 시도가 있습니다. 현재 처리 상태를 확인해 주세요.");
		}

		try {
			control.blockAttemptAndAdvance(request.attemptNumber(), request.externalMemberId(), request.amount(),
				request.grantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict("기존 출금 시도 정보가 일치하지 않습니다.");
		}

		controls.flush();

		// 이 트랜잭션이 커밋되면 이전 시도 번호는 더 이상 실행할 수 없다.
		return PremiumPaymentResolutionResponse.retryAllowed(request, nextAttemptNumber);
	}

	private PremiumPaymentResponse existingPayment(PremiumPaymentRequest request, BankTransaction transaction) {
		if (transaction.getHoneyAmount() != request.honeyAmount() || transaction.getAmount() != request.amount() || !"KRW".equals(transaction.getCurrency())
			|| transaction.getCompletedAt() == null) {
			throw conflict("기존 성공 거래의 금액 또는 완료 정보가 다릅니다.");
		}

		Long grantId = transaction.getDebitGrantId();

		if (grantId == null) {
			throw conflict("기존 성공 거래의 출금 동의를 확인할 수 없습니다.");
		}

		AccountAccessGrant grant = grants.findById(grantId).orElseThrow(() -> conflict("기존 성공 거래의 출금 동의를 찾을 수 없습니다."));

		ExternalMemberLink link = links.findById(grant.getLinkId())
			.orElseThrow(() -> conflict("기존 성공 거래의 회원 연결을 찾을 수 없습니다."));

		if (grant.getServiceCode() != ServiceCode.INSURANCE || grant.getScope() != Scope.PREMIUM_PAYMENT
			|| link.getServiceCode() != ServiceCode.INSURANCE || !link.getExternalMemberId()
			.equals(request.externalMemberId()) || !Objects.equals(link.getCustomerId(), grant.getCustomerId())
			|| !Objects.equals(grant.getAccountId(), transaction.getSourceAccountId())) {
			throw conflict("기존 성공 거래의 회원 정보가 일치하지 않습니다.");
		}

		// 완료 거래 회수에는 현재 동의·회원 연결의 철회 여부를 적용하지 않는다.
		Long sourceId = transaction.getSourceAccountId();
		Long destinationId = transaction.getDestinationAccountId();

		if (sourceId == null || destinationId == null) {
			throw conflict("기존 성공 거래의 계좌 정보가 없습니다.");
		}

		Map<Long, String> accountRefs = accounts.findByIdIn(List.of(sourceId, destinationId))
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		String sourceAccountRef = accountRefs.get(sourceId);
		String insurerAccountRef = accountRefs.get(destinationId);

		if (sourceAccountRef == null || insurerAccountRef == null) {
			throw conflict("기존 성공 거래의 계좌를 찾을 수 없습니다.");
		}

		return new PremiumPaymentResponse(request.contractId(), request.installmentNumber(),
			transaction.getTransactionRef(), sourceAccountRef, insurerAccountRef, transaction.getAmount(),
			transaction.getCurrency(),
			transaction.getCompletedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET), transaction.getHoneyAmount());
	}

	private ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}