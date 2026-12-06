package com.wonday.insurance.payout;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankClaimPayoutResponse;
import com.wonday.insurance.banking.WonbankTransactionSucceededEvent;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class InsurancePayoutCallbackService {

	private final InsurancePayoutResultStore results;

	@Transactional(propagation = Propagation.MANDATORY)
	public void apply(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "지급 완료 이벤트가 필요합니다.");

		if (!"INSURANCE".equals(event.clientService()) || !"CLAIM_PAYOUT".equals(event.transactionType())
			|| !"SUCCEEDED".equals(event.status())) {

			throw new IllegalArgumentException("보험금 지급 성공 이벤트가 아닙니다.");
		}

		String prefix = "claim-payout:";

		if (!event.businessReference().startsWith(prefix)) {
			throw new IllegalArgumentException("보험금 지급 업무 참조값이 올바르지 않습니다.");
		}

		long payoutId = Long.parseLong(event.businessReference().substring(prefix.length()));

		WonbankClaimPayoutResponse response = new WonbankClaimPayoutResponse(payoutId, event.transactionRef(),
			event.sourceAccountRef(), event.destinationAccountRef(), event.amount(), event.currency(),
			event.completedAt());

		results.completeFromCallback(payoutId, response);
	}
}