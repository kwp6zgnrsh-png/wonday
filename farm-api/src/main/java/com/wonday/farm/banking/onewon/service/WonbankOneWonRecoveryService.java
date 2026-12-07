package com.wonday.farm.banking.onewon.service;

import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartStore.RecoveryTarget;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankOneWonRecoveryService {
	private final WonbankOneWonStartStore starts;
	private final WonbankOneWonConfirmStore confirmations;
	private final WonbankOneWonClient client;

	@Transactional(propagation = Propagation.NEVER)
	public boolean recoverExpired(long memberId) {
		Optional<RecoveryTarget> found = starts.expiredPending(memberId);
		if (found.isEmpty()) return false;
		RecoveryTarget target = found.orElseThrow();
		// 회원·인증 잠금을 해제한 뒤 원뱅킹의 최종 상태를 확인한다.
		WonbankOneWonRecoveryResponse response = client.recover(target.verificationRef(), memberId);
		if (!target.verificationRef().equals(response.verificationRef())
			|| !target.expiresAt().equals(response.expiresAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime())) {
			throw new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
		}
		if (response.status() == WonbankOneWonRecoveryResponse.Status.VERIFIED) {
			confirmations.recordVerified(memberId, target.requestRef(), Objects.requireNonNull(response.confirmation()));
			return true;
		}
		if (response.status() != WonbankOneWonRecoveryResponse.Status.PENDING) {
			starts.recordRecoveredTerminal(memberId, target, response);
		}
		// 통신 실패·미발견·원뱅킹의 PENDING은 임의 만료나 새 입금으로 바꾸지 않는다.
		return false;
	}
}
