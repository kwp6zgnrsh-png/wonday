package com.wonday.insurance.premium;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banklink.WonbankAccountLinkException;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumPaymentCandidateProcessor {

	private final PremiumPaymentPreparationService preparations;
	private final PremiumPaymentService payments;
	private final PremiumPaymentStartRetryStore retries;

	@Transactional(propagation = Propagation.NEVER)
	public void payAutomatically(PremiumPaymentCandidate candidate) {
		Optional<PremiumPaymentPlan> prepared;

		try {
			prepared = preparations.prepareAutomatic(candidate);
		} catch (WonbankAccountLinkException exception) {
			// 출금 계좌나 동의를 사용할 수 없어 준비가 롤백된 경우.
			retries.schedule(candidate, exception.getCode());
			return;
		} catch (PremiumBillingException exception) {
			// 잘못된 입력이나 내부 장애까지 정상적인 재시도로 숨기지 않는다.
			if (exception.getStatus().value() != 409) {
				throw exception;
			}

			retries.schedule(candidate, exception.getCode());
			return;
		} catch (ResponseStatusException exception) {
			int status = exception.getStatusCode().value();

			if (status != 401 && status != 403) {
				throw exception;
			}

			// 후보 조회 이후 회원의 역할이 바뀐 경우에도
			// 같은 후보를 매 실행마다 즉시 반복하지 않는다.
			retries.schedule(candidate, "PREMIUM_AUTO_PAYMENT_MEMBER_NOT_AUTHORIZED");
			return;
		}

		if (prepared.isEmpty()) {
			return;
		}

		// 반드시 준비 단계의 catch 범위 밖에서 실행한다.
		// 여기서 발생한 오류를 READY 재시도 예약으로 처리하면 안 된다.
		payments.executePrepared(prepared.orElseThrow());
	}

	@Transactional(propagation = Propagation.NEVER)
	public void confirm(PremiumPaymentCandidate candidate) {
		// 기존 요청 스냅샷으로 조회하고 필요한 경우 동일 요청을 재전송한다.
		// 현재 자동출금 설정이나 신규 출금 재시도 저장소를 사용하지 않는다.
		payments.confirm(candidate);
	}
}