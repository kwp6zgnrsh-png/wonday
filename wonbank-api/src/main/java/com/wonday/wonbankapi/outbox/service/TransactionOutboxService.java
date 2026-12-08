package com.wonday.wonbankapi.outbox.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.AccountRefView;
import com.wonday.wonbankapi.outbox.dto.TransactionSucceededEvent;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class TransactionOutboxService {

	private static final int SCHEMA_VERSION = 1;

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final OutboxEventRepository events;
	private final BankAccountRepository accounts;
	private final ObjectMapper objectMapper;

	@Transactional(propagation = Propagation.MANDATORY)
	public OutboxEvent recordSucceeded(BankTransaction transaction) {
		requireSucceededTransaction(transaction);

		Optional<OutboxEvent> existing = events.findByTransactionIdAndEventType(transaction.getId(),
			OutboxEvent.TRANSACTION_SUCCEEDED);

		if (existing.isPresent()) {
			return existing.get();
		}

		String eventRef = UUID.randomUUID().toString();

		TransactionSucceededEvent body = createBody(transaction, eventRef);

		// 직렬화 실패도 호출부로 전달하여 거래 전체를 롤백한다.
		String payload = objectMapper.writeValueAsString(body);

		OutboxEvent event = OutboxEvent.pending(transaction, eventRef, payload);

		// 이벤트 저장 실패도 잔액·거래·원장과 함께 롤백되어야 한다.
		return events.saveAndFlush(event);
	}

	private TransactionSucceededEvent createBody(BankTransaction transaction, String eventRef) {
		Long sourceId = transaction.getSourceAccountId();

		Long destinationId = Objects.requireNonNull(transaction.getDestinationAccountId(), "입금 계좌 ID가 필요합니다.");

		if (sourceId == null && transaction.getTransactionType() != TransactionType.MOCK_FUNDING) {
			throw new IllegalStateException("모의 자금 공급 외의 거래에는 출금 계좌가 필요합니다.");
		}

		List<Long> accountIds = new ArrayList<>();

		if (sourceId != null) {
			accountIds.add(sourceId);
		}

		accountIds.add(destinationId);

		Map<Long, String> accountRefs = accounts.findByIdIn(accountIds)
			.stream()
			.collect(Collectors.toMap(AccountRefView::getId, AccountRefView::getAccountRef));

		String sourceAccountRef = sourceId == null ? null : requireAccountRef(accountRefs, sourceId);

		String destinationAccountRef = requireAccountRef(accountRefs, destinationId);

		OffsetDateTime completedAt = Objects.requireNonNull(transaction.getCompletedAt(), "성공한 거래의 완료 시각이 필요합니다.")
			.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(KOREA_OFFSET);

		return new TransactionSucceededEvent(transaction.getHoneyAmount() > 0 ? 2 : SCHEMA_VERSION, eventRef, OutboxEvent.TRANSACTION_SUCCEEDED, completedAt,
			transaction.getClientService(), transaction.getTransactionRef(), transaction.getTransactionType(),
			transaction.getBusinessReference(), sourceAccountRef, destinationAccountRef, transaction.getAmount(),
			transaction.getCurrency(), transaction.getStatus(), completedAt, transaction.getHoneyAmount());
	}

	private String requireAccountRef(Map<Long, String> accountRefs, Long accountId) {
		String accountRef = accountRefs.get(accountId);

		if (accountRef == null || accountRef.isBlank()) {
			throw new IllegalStateException("거래 계좌의 참조값을 찾을 수 없습니다.");
		}

		return accountRef;
	}

	private void requireSucceededTransaction(BankTransaction transaction) {
		Objects.requireNonNull(transaction, "이벤트를 생성할 거래가 필요합니다.");

		if (transaction.getId() == null || transaction.getId() <= 0) {
			throw new IllegalArgumentException("저장된 거래만 이벤트를 생성할 수 있습니다.");
		}

		if (transaction.getStatus() != Status.SUCCEEDED) {
			throw new IllegalArgumentException("성공한 거래만 완료 이벤트를 생성할 수 있습니다.");
		}
	}
}