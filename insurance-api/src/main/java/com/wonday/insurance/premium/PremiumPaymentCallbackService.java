package com.wonday.insurance.premium;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankPremiumPaymentResponse;
import com.wonday.insurance.banking.WonbankTransactionSucceededEvent;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class PremiumPaymentCallbackService {

	private final PremiumPaymentResultStore results;

	@Transactional(propagation = Propagation.MANDATORY)
	public void apply(WonbankTransactionSucceededEvent event) {
		Objects.requireNonNull(event, "수납 완료 이벤트가 필요합니다.");

		if (!"INSURANCE".equals(event.clientService()) || !"PREMIUM".equals(event.transactionType())
			|| !"SUCCEEDED".equals(event.status())) {

			throw new IllegalArgumentException("보험료 수납 성공 이벤트가 아닙니다.");
		}

		String[] parts = event.businessReference().split(":", -1);

		if (parts.length != 3 || !"premium".equals(parts[0])) {
			throw new IllegalArgumentException("보험료 수납 업무 참조값이 올바르지 않습니다.");
		}

		long contractId = Long.parseLong(parts[1]);
		long installmentNumber = Long.parseLong(parts[2]);

		WonbankPremiumPaymentResponse response = new WonbankPremiumPaymentResponse(contractId, installmentNumber,
			event.transactionRef(), event.sourceAccountRef(), event.destinationAccountRef(), event.amount(),
			event.currency(), event.completedAt(), event.honeyAmount());

		results.completeFromCallback(response);
	}
}