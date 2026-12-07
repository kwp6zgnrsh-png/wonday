package com.wonday.farm.salary.payment.service;

import java.util.Objects;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.client.WonbankSalaryPaymentClient;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;
import com.wonday.farm.salary.payment.exception.SalaryPaymentException;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentExecutionService {

	private final SalaryPaymentPreparationService preparations;
	private final WonbankSalaryPaymentClient bank;
	private final SalaryPaymentResultStore results;
	private final long retrySeconds;

	public SalaryPaymentExecutionService(SalaryPaymentPreparationService preparations, WonbankSalaryPaymentClient bank,
		SalaryPaymentResultStore results, @Value("${farm.wonbank.salary-payment.retry-seconds:30}") long retrySeconds) {
		if (retrySeconds <= 0 || retrySeconds > 86_400L) {
			throw new IllegalArgumentException("급여 재확인 간격은 1~86400초여야 합니다.");
		}

		this.preparations = preparations;
		this.bank = bank;
		this.results = results;
		this.retrySeconds = retrySeconds;
	}

	@Transactional(propagation = Propagation.NEVER)
	public Outcome execute(long workAssignmentId) {
		Optional<SalaryPaymentPreparation> prepared;

		try {
			prepared = preparations.prepare(workAssignmentId);
		} catch (SalaryPaymentException exception) {
			if (exception.getReason() == SalaryPaymentException.Reason.PAYMENT_NOT_FOUND) {
				return Outcome.SKIPPED;
			}

			boolean accepted = results.deferReady(workAssignmentId, "SALARY_" + exception.getReason().name(),
				retrySeconds);

			return accepted ? Outcome.SKIPPED : Outcome.STALE;
		}

		if (prepared.isEmpty()) {
			return Outcome.SKIPPED;
		}

		SalaryPaymentPreparation preparation = prepared.orElseThrow();
		WonbankSalaryPaymentResult result;

		try {
			result = requestOrRecover(preparation);
		} catch (WonbankCommunicationException exception) {
			return defer(preparation, "WONBANK_" + exception.getReason().name());
		} catch (WonbankSalaryPaymentException exception) {
			return handleRejection(preparation, exception);
		}

		boolean accepted = results.complete(preparation, result);

		return accepted ? Outcome.COMPLETED : Outcome.STALE;
	}

	private Outcome handleRejection(SalaryPaymentPreparation preparation, WonbankSalaryPaymentException exception) {
		Reason reason = exception.getReason();

		if (reason == Reason.ATTEMPT_BLOCKED) {
			// 이전 정리는 성공했지만 응답이 끊겼을 수 있다.
			// 현재 계좌 설정과 관계없이 정리 결과부터 회수한다.
			return resolveAttempt(preparation);
		}

		boolean mayReplace = reason == Reason.NOT_AUTHORIZED || reason == Reason.CONFLICT;

		if (mayReplace && preparations.hasReplacement(preparation)) {
			return resolveAttempt(preparation);
		}

		return defer(preparation, "WONBANK_SALARY_" + reason.name());
	}

	private Outcome resolveAttempt(SalaryPaymentPreparation preparation) {
		WonbankSalaryPaymentResolution resolution;

		try {
			resolution = bank.resolve(preparation.request(), preparation.employerAccountRef(),
				preparation.workerAccountRef());
		} catch (WonbankCommunicationException exception) {
			return defer(preparation, "WONBANK_RESOLUTION_" + exception.getReason().name());
		} catch (WonbankSalaryPaymentException exception) {
			return defer(preparation, "WONBANK_RESOLUTION_" + exception.getReason().name());
		}

		// DB 저장은 통신 예외 처리 범위 밖에서 실행한다.
		if (resolution.status() == WonbankSalaryPaymentResolution.Status.PAID) {
			boolean accepted = results.complete(preparation, Objects.requireNonNull(resolution.payment()));

			return accepted ? Outcome.COMPLETED : Outcome.STALE;
		}

		boolean accepted = results.allowNextAttempt(preparation, resolution);

		return accepted ? Outcome.RETRY_READY : Outcome.STALE;
	}

	private WonbankSalaryPaymentResult requestOrRecover(SalaryPaymentPreparation preparation) {
		if (preparation.recovery()) {
			Optional<WonbankSalaryPaymentResult> existing = bank.find(preparation.request().workAssignmentId(),
				preparation.request().amount(), preparation.employerAccountRef(), preparation.workerAccountRef());

			if (existing.isPresent()) {
				return existing.orElseThrow();
			}
		}

		return bank.pay(preparation.request(), preparation.employerAccountRef(), preparation.workerAccountRef());
	}

	private Outcome defer(SalaryPaymentPreparation preparation, String errorCode) {
		boolean accepted = results.defer(preparation, errorCode, retrySeconds);

		return accepted ? Outcome.CONFIRMING : Outcome.STALE;
	}

	public enum Outcome {
		COMPLETED, CONFIRMING, RETRY_READY, SKIPPED, STALE
	}
}