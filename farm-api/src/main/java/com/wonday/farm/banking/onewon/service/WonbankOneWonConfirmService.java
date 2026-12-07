package com.wonday.farm.banking.onewon.service;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.banking.onewon.service.WonbankOneWonConfirmStore.Plan;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankOneWonConfirmService {

	private final WonbankOneWonConfirmStore store;
	private final WonbankOneWonClient client;

	@Transactional(propagation = Propagation.NEVER)
	public WonbankOneWonConfirmResponse confirm(long memberId, String requestRef, String confirmationRef, String code) {
		Plan plan = store.prepare(memberId, requestRef, confirmationRef, code);

		if (plan.cachedResponse() != null) {
			return Objects.requireNonNull(plan.cachedResponse());
		}

		WonbankOneWonConfirmResponse response;

		try {
			response = client.confirm(plan.verificationRef(), plan.request(), plan.requestKey());
		} catch (WonbankOneWonException exception) {
			Reason reason = exception.getReason();

			if (reason == Reason.EXPIRED || reason == Reason.LOCKED) {
				store.recordTerminalFailure(memberId, plan.requestRef(), reason);
			}

			throw exception;
		}

		// 통신 실패 시 PENDING을 유지한다.
		// 결과 저장 실패는 원뱅킹 통신 실패로 바꾸지 않는다.
		return store.recordVerified(memberId, plan.requestRef(), response);
	}
}