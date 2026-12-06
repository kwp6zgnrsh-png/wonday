package com.wonday.insurance.banking;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.payout.InsurancePayoutCallbackService;
import com.wonday.insurance.premium.PremiumPaymentCallbackService;
import com.wonday.insurance.premium.PremiumPaymentCallbackService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankCallbackInboxProcessor {

	private final WonbankCallbackInboxRepository inboxes;
	private final WonbankCallbackJson json;
	private final InsurancePayoutCallbackService payouts;
	private final EntityManager entityManager;
	private final Clock clock;
	private final PremiumPaymentCallbackService premiums;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public boolean process(long inboxId) {
		WonbankCallbackInbox inbox = inboxes.findForUpdateById(inboxId)
			.orElseThrow(() -> new IllegalStateException("처리할 콜백 수신 기록이 없습니다."));

		entityManager.refresh(inbox, LockModeType.PESSIMISTIC_WRITE);

		if (inbox.getStatus() == WonbankCallbackInbox.Status.PROCESSED) {
			return true;
		}

		LocalDateTime now = nowUtc();

		if (now.isBefore(inbox.getNextAttemptAt())) {
			return false;
		}

		WonbankTransactionSucceededEvent event = json.read(inbox.getPayload());

		validateStoredEvent(inbox, event);

		switch (event.transactionType()) {
			case "CLAIM_PAYOUT" -> payouts.apply(event);

			case "PREMIUM" -> premiums.apply(event);

			case "ONE_WON_VERIFICATION" -> {
				// 입금 성공 통지는 수신함에 보관하는 것으로 처리를 마친다.
				// 인증번호 확인이나 회원·계좌 연결 완료로 전환하지 않는다.
				// 금액 1원·성공 상태·인증 UUID는 이벤트 DTO에서 검증했다.
			}

			default -> throw new IllegalStateException("지원하지 않는 원뱅킹 거래 종류입니다.");
		}

		// 지급 건·청구·이력과 수신함 완료를 같은 트랜잭션으로 저장한다.
		inbox.markProcessed(nowUtc());
		inboxes.flush();

		return true;
	}

	private void validateStoredEvent(WonbankCallbackInbox inbox, WonbankTransactionSucceededEvent event) {
		if (!inbox.getEventRef().equals(event.eventRef()) || !inbox.getTransactionRef().equals(event.transactionRef())
			|| !inbox.getTransactionType().equals(event.transactionType()) || !inbox.getBusinessReference()
			.equals(event.businessReference()) || !inbox.getPayloadSha256().equals(json.fingerprint(event))) {

			throw new IllegalStateException("수신함의 이벤트 식별값과 본문이 일치하지 않습니다.");
		}
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}