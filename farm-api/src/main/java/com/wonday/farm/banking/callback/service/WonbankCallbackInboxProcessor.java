package com.wonday.farm.banking.callback.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox;
import com.wonday.farm.banking.callback.entity.WonbankCallbackInbox.Status;
import com.wonday.farm.banking.callback.repository.WonbankCallbackInboxRepository;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.salary.payment.service.SalaryPaymentResultStore;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
public class WonbankCallbackInboxProcessor {

	private final WonbankCallbackInboxRepository inboxes;
	private final WonbankCallbackJson json;
	private final SalaryPaymentResultStore salaries;
	private final EntityManager entityManager;
	private final Clock clock;

	public WonbankCallbackInboxProcessor(WonbankCallbackInboxRepository inboxes, WonbankCallbackJson json,
		SalaryPaymentResultStore salaries, EntityManager entityManager, @Qualifier("farmWonbankClock") Clock clock) {
		this.inboxes = inboxes;
		this.json = json;
		this.salaries = salaries;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean process(long inboxId) {
		if (inboxId <= 0) {
			throw new IllegalArgumentException("콜백 수신 기록 ID는 양수여야 합니다.");
		}

		WonbankCallbackInbox inbox = inboxes.findByIdForUpdate(inboxId)
			.orElseThrow(() -> new IllegalStateException("처리할 콜백 수신 기록이 없습니다."));

		entityManager.refresh(inbox, LockModeType.PESSIMISTIC_WRITE);

		if (inbox.getStatus() == Status.PROCESSED) {
			return true;
		}

		if (nowUtc().isBefore(inbox.getNextAttemptAt())) {
			return false;
		}

		WonbankTransactionSucceededEvent event = json.read(inbox.getPayload());

		validateStoredEvent(inbox, event);

		switch (event.transactionType()) {
			case "SALARY" -> applySalary(event);

			case "ONE_WON_VERIFICATION" -> {
				// 입금 성공 통지를 수신했다는 기록만 완료한다.
				// 인증번호 확인·회원 연결 완료로 변경하지 않는다.
			}

			default -> throw new IllegalStateException("지원하지 않는 원뱅킹 거래 종류입니다.");
		}

		// 급여 PAID 변경과 inbox 완료가 같은 트랜잭션으로 커밋된다.
		inbox.markProcessed(nowUtc());
		inboxes.flush();

		return true;
	}

	private void applySalary(WonbankTransactionSucceededEvent event) {
		long workAssignmentId = event.workAssignmentId();

		WonbankSalaryPaymentResult result = new WonbankSalaryPaymentResult(workAssignmentId, event.transactionRef(),
			event.sourceAccountRef(), event.destinationAccountRef(), event.amount(), event.currency(),
			event.completedAt());

		salaries.completeFromCallback(workAssignmentId, result);
	}

	private void validateStoredEvent(WonbankCallbackInbox inbox, WonbankTransactionSucceededEvent event) {
		if (!inbox.getEventRef().equals(event.eventRef()) || !inbox.getTransactionRef().equals(event.transactionRef())
			|| !inbox.getTransactionType().equals(event.transactionType()) || !inbox.getBusinessReference()
			.equals(event.businessReference()) || !inbox.hasSameFingerprint(json.fingerprint(event))) {
			throw new IllegalStateException("수신함의 이벤트 식별값과 본문이 일치하지 않습니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
	}
}