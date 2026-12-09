package com.wonday.wonbankapi.notification.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.Status;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BankNotificationCreationService {

	private final OutboxEventRepository events;
	private final BankTransactionRepository transactions;
	private final BankEntryRepository entries;
	private final BankAccountRepository accounts;
	private final BankNotificationRepository notifications;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public int createForEvent(Long eventId) {
		if (eventId == null || eventId <= 0) {
			throw new IllegalArgumentException("유효한 outbox 이벤트 ID가 필요합니다.");
		}

		// 같은 이벤트의 알림 생성은 한 번에 하나의 트랜잭션만 수행한다.
		OutboxEvent event = events.findForNotificationById(eventId)
			.orElseThrow(() -> new IllegalStateException("알림 대상 이벤트를 찾을 수 없습니다."));

		if (!OutboxEvent.TRANSACTION_SUCCEEDED.equals(event.getEventType())) {
			throw new IllegalArgumentException("거래 완료 이벤트만 입출금 알림을 생성할 수 있습니다.");
		}

		BankTransaction transaction = transactions.findById(event.getTransactionId())
			.orElseThrow(() -> new IllegalStateException("이벤트의 거래를 찾을 수 없습니다."));

		if (transaction.getStatus() != Status.SUCCEEDED) {
			throw new IllegalStateException("성공한 거래만 입출금 알림을 생성할 수 있습니다.");
		}

		List<BankEntry> ledger = entries.findByTransactionIdOrderByEntryNoAsc(transaction.getId());

		validateLedger(transaction, ledger);

		List<BankNotification> pending = new ArrayList<>();
		LocalDateTime createdAt = nowUtc();

		for (BankEntry entry : ledger) {
			if (notifications.findByOutboxEventIdAndEntryId(event.getId(), entry.getId()).isPresent()) {
				continue;
			}

			BankAccount account = accounts.findById(entry.getAccountId())
				.orElseThrow(() -> new IllegalStateException("원장의 계좌를 찾을 수 없습니다."));

			LocalDateTime notificationTime = latest(createdAt, event.getOccurredAt(), entry.getRecordedAt());

			pending.add(BankNotification.create(event, entry, account, notificationTime));
		}

		if (!pending.isEmpty()) {
			notifications.saveAllAndFlush(pending);
		}

		return pending.size();
	}

	private void validateLedger(BankTransaction transaction, List<BankEntry> ledger) {
		if (transaction.getAmount() <= 0) {
			throw new IllegalStateException("거래 금액이 올바르지 않습니다.");
		}

		if (transaction.getTransactionType() == TransactionType.MOCK_FUNDING) {
			if (ledger.size() != 1) {
				throw new IllegalStateException("모의 자금 공급에는 입금 원장 한 건이 필요합니다.");
			}

			validateEntry(ledger.getFirst(), transaction, 2, transaction.getDestinationAccountId(),
				transaction.getAmount());

			return;
		}

		if (transaction.getTransactionType() == TransactionType.PREMIUM && transaction.getHoneyAmount() > 0) {
			int expected = transaction.getCashAmount() > 0 ? 3 : 2;
			if (ledger.size() != expected) throw new IllegalStateException("꿀머니 수납의 원장 구성이 다릅니다.");
			int index = 0;
			if (transaction.getCashAmount() > 0) {
				validateEntry(ledger.get(index++), transaction, 1, transaction.getSourceAccountId(), -transaction.getCashAmount());
			}
			validateEntry(ledger.get(index++), transaction, 2, transaction.getDestinationAccountId(), transaction.getAmount());
			validateEntry(ledger.get(index), transaction, 3, transaction.getHoneyFundingAccountId(), -transaction.getHoneyAmount());
			return;
		}

		if (ledger.size() != 2) {
			throw new IllegalStateException("이체 거래에는 출금·입금 원장 두 건이 필요합니다.");
		}

		validateEntry(ledger.get(0), transaction, 1, transaction.getSourceAccountId(), -transaction.getAmount());

		validateEntry(ledger.get(1), transaction, 2, transaction.getDestinationAccountId(), transaction.getCreditAmount());
	}

	private void validateEntry(BankEntry entry, BankTransaction transaction, int expectedEntryNo,
		Long expectedAccountId, long expectedAmount) {
		if (entry.getId() == null || entry.getId() <= 0 || expectedAccountId == null || !Objects.equals(
			entry.getTransactionId(), transaction.getId()) || entry.getEntryNo() != expectedEntryNo || !Objects.equals(
			entry.getAccountId(), expectedAccountId) || entry.getAmountSigned() != expectedAmount || !Objects.equals(
			entry.getCurrency(), transaction.getTransactionType() == TransactionType.FX_EXCHANGE && expectedEntryNo == 2
                ? transaction.getCreditCurrency() : transaction.getCurrency())) {
			throw new IllegalStateException("원장의 거래·순번·계좌·금액·통화가 일치하지 않습니다.");
		}
	}

	private LocalDateTime latest(LocalDateTime current, LocalDateTime occurredAt, LocalDateTime recordedAt) {
		Objects.requireNonNull(occurredAt, "이벤트 발생 시각이 필요합니다.");
		Objects.requireNonNull(recordedAt, "원장 기록 시각이 필요합니다.");

		// 서버 간 시계 차이가 있어도 원장 기록보다 이른 시각을 저장하지 않는다.
		LocalDateTime result = current.isBefore(occurredAt) ? occurredAt : current;

		return result.isBefore(recordedAt) ? recordedAt : result;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}