package com.wonday.farm.banking.onewon.service;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartStore.Plan;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankOneWonStartService {

	private final WonbankOneWonStartStore store;
	private final WonbankOneWonClient client;
	private final WonbankOneWonRecoveryService recoveries;

	@Transactional(propagation = Propagation.NEVER)
	public WonbankOneWonStartResponse start(long memberId, String requestRef, String bankCode, String accountNumber) {
		if (recoveries.recoverExpired(memberId)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
				"이전 인증의 성공 결과를 복구했습니다. 현재 회원 연결 상태를 확인해 주세요.");
		}
		Plan plan = store.prepare(memberId, requestRef, bankCode, accountNumber);

		if (plan.cachedResponse() != null) {
			return Objects.requireNonNull(plan.cachedResponse());
		}

		WonbankOneWonStartResponse response;

		try {
			// 준비 트랜잭션이 커밋된 후 호출한다.
			response = client.start(plan.request(), plan.requestKey());
		} catch (WonbankOneWonException exception) {
			switch (exception.getReason()) {
				case INVALID_REQUEST, NOT_AUTHORIZED, NOT_FOUND -> store.recordRejected(memberId, plan.requestRef());

				default -> {
					// 충돌·서버 인증 문제·장애는 기존 요청을 보존한다.
				}
			}

			throw exception;
		}

		// 통신 시간 초과는 위 catch에 들어가지 않으므로 STARTING을 유지한다.
		// DB 저장 실패도 통신 실패로 바꾸지 않는다.
		return store.recordStarted(memberId, plan.requestRef(), response);
	}
}