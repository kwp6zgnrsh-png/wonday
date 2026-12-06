package com.wonday.wonbankapi.payout.service;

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
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResolutionResponse;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResponse;
import com.wonday.wonbankapi.payout.entity.ClaimPayoutControl;
import com.wonday.wonbankapi.payout.repository.ClaimPayoutControlRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ClaimPayoutResolutionService {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final ClaimPayoutControlService controlService;
	private final ClaimPayoutControlRepository controls;
	private final BankTransactionRepository transactions;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final ExternalMemberLinkRepository links;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public ClaimPayoutResolutionResponse resolve(ServiceCode serviceCode, ClaimPayoutRequest request) {
		if (serviceCode != ServiceCode.INSURANCE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험 서버만 보험금 지급 시도를 정리할 수 있습니다.");
		}

		Objects.requireNonNull(request, "기존 보험금 지급 요청이 필요합니다.");

		// 실제 지급과 같은 제어 행을 잠근다.
		// 지급이 먼저 시작됐다면 해당 트랜잭션의 종료를 기다린다.
		ClaimPayoutControl control = controlService.lock(request);

		if (request.attemptNumber() > control.getAttemptNumber()) {
			throw conflict("아직 허용하지 않은 지급 시도입니다.");
		}

		Optional<BankTransaction> found = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
			ClientService.INSURANCE, TransactionType.CLAIM_PAYOUT, request.businessReference());

		if (found.isPresent()) {
			BankTransaction transaction = found.orElseThrow();

			entityManager.refresh(transaction);

			if (transaction.getStatus() != Status.SUCCEEDED) {
				throw conflict("기존 금융거래의 결과를 먼저 확인해야 합니다.");
			}

			return ClaimPayoutResolutionResponse.paid(request, existingPayment(request, transaction));
		}

		long nextAttemptNumber;

		try {
			nextAttemptNumber = Math.incrementExact(request.attemptNumber());
		} catch (ArithmeticException exception) {
			throw conflict("더 이상 지급 시도 번호를 증가시킬 수 없습니다.");
		}

		if (control.getAttemptNumber() > nextAttemptNumber) {
			throw conflict("더 새로운 지급 시도가 있습니다.");
		}

		try {
			control.blockAttemptAndAdvance(request.attemptNumber(), request.externalMemberId(), request.amount(),
				request.grantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict("정리할 기존 지급 시도 정보가 일치하지 않습니다.");
		}

		controls.flush();

		// 이 트랜잭션이 커밋되면 이전 번호의 지급 요청은 차단된다.
		return ClaimPayoutResolutionResponse.retryAllowed(request, nextAttemptNumber);
	}

	private ClaimPayoutResponse existingPayment(ClaimPayoutRequest request, BankTransaction transaction) {
		if (transaction.getAmount() != request.amount() || !"KRW".equals(transaction.getCurrency())
			|| transaction.getCompletedAt() == null) {

			throw conflict("기존 성공 거래의 금액 또는 완료 정보가 다릅니다.");
		}

		Long grantId = transaction.getCreditGrantId();

		if (grantId == null) {
			throw conflict("기존 성공 거래의 수령 동의를 확인할 수 없습니다.");
		}

		AccountAccessGrant grant = grants.findById(grantId).orElseThrow(() -> conflict("기존 성공 거래의 수령 동의가 없습니다."));

		ExternalMemberLink link = links.findById(grant.getLinkId())
			.orElseThrow(() -> conflict("기존 성공 거래의 회원 연결이 없습니다."));

		if (grant.getServiceCode() != ServiceCode.INSURANCE || grant.getScope() != Scope.PAYOUT_RECEIVE
			|| link.getServiceCode() != ServiceCode.INSURANCE || !link.getExternalMemberId()
			.equals(request.externalMemberId()) || !Objects.equals(link.getCustomerId(), grant.getCustomerId())
			|| !Objects.equals(grant.getAccountId(), transaction.getDestinationAccountId())) {

			throw conflict("기존 성공 거래의 수령 회원 정보가 일치하지 않습니다.");
		}

		// 과거 성공 결과 회수에는 현재 동의·연결의 철회 여부를 적용하지 않는다.
		Long sourceId = transaction.getSourceAccountId();
		Long destinationId = transaction.getDestinationAccountId();

		if (sourceId == null || destinationId == null) {
			throw conflict("기존 성공 거래의 계좌 정보가 없습니다.");
		}

		Map<Long, String> accountRefs = accounts.findByIdIn(List.of(sourceId, destinationId))
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		String insurerAccountRef = accountRefs.get(sourceId);
		String destinationAccountRef = accountRefs.get(destinationId);

		if (insurerAccountRef == null || destinationAccountRef == null) {
			throw conflict("기존 성공 거래의 계좌 참조값이 없습니다.");
		}

		return new ClaimPayoutResponse(request.payoutId(), transaction.getTransactionRef(), insurerAccountRef,
			destinationAccountRef, transaction.getAmount(), transaction.getCurrency(),
			transaction.getCompletedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}
}