package com.wonday.wonbankapi.transaction.service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.transaction.dto.InternalTransactionResponse;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class InternalTransactionQueryService {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final BankTransactionRepository transactions;
	private final BankAccountRepository accounts;

	public InternalTransactionResponse findPremiumPayment(ServiceCode serviceCode, long contractId,
		long installmentNumber) {
		requireService(serviceCode, ServiceCode.INSURANCE);

		requirePositive(contractId, "보험 계약 ID");
		requirePositive(installmentNumber, "납부 회차");

		String businessReference = "premium:" + contractId + ":" + installmentNumber;

		return find(ClientService.INSURANCE, TransactionType.PREMIUM, businessReference);
	}

	public InternalTransactionResponse findClaimPayout(ServiceCode serviceCode, long payoutId) {
		requireService(serviceCode, ServiceCode.INSURANCE);
		requirePositive(payoutId, "보험금 지급 건 ID");

		return find(ClientService.INSURANCE, TransactionType.CLAIM_PAYOUT, "claim-payout:" + payoutId);
	}

	public InternalTransactionResponse findSalaryPayment(ServiceCode serviceCode, long workAssignmentId) {
		requireService(serviceCode, ServiceCode.FARM);
		requirePositive(workAssignmentId, "근로배정 ID");

		return find(ClientService.FARM, TransactionType.SALARY, "salary:" + workAssignmentId);
	}

	private InternalTransactionResponse find(ClientService clientService, TransactionType transactionType,
		String businessReference) {
		BankTransaction transaction = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(
				clientService, transactionType, businessReference)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "현재 조회 가능한 거래 기록이 없습니다."));

		return toResponse(transaction);
	}

	private InternalTransactionResponse toResponse(BankTransaction transaction) {
		Long sourceId = Objects.requireNonNull(transaction.getSourceAccountId(), "금융거래의 출금 계좌 ID가 없습니다.");

		Long destinationId = Objects.requireNonNull(transaction.getDestinationAccountId(), "금융거래의 입금 계좌 ID가 없습니다.");

		Map<Long, String> accountRefs = accounts.findByIdIn(List.of(sourceId, destinationId))
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		String sourceAccountRef = Objects.requireNonNull(accountRefs.get(sourceId), "금융거래의 출금 계좌를 찾을 수 없습니다.");

		String destinationAccountRef = Objects.requireNonNull(accountRefs.get(destinationId),
			"금융거래의 입금 계좌를 찾을 수 없습니다.");

		return new InternalTransactionResponse(transaction.getTransactionRef(), transaction.getTransactionType(),
			transaction.getBusinessReference(), sourceAccountRef, destinationAccountRef, transaction.getAmount(),
			transaction.getCurrency(), transaction.getStatus(), transaction.getFailureCode(),
			toKoreaTime(transaction.getRequestedAt()), toKoreaTime(transaction.getCompletedAt()), transaction.getHoneyAmount());
	}

	private void requireService(ServiceCode actual, ServiceCode expected) {
		if (actual == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "서버 인증이 필요합니다.");
		}

		if (actual != expected) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 거래를 조회할 권한이 없습니다.");
		}
	}

	private void requirePositive(long value, String fieldName) {
		if (value <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, fieldName + "는 양수여야 합니다.");
		}
	}

	private OffsetDateTime toKoreaTime(LocalDateTime time) {
		if (time == null) {
			return null;
		}

		return time.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET);
	}
}