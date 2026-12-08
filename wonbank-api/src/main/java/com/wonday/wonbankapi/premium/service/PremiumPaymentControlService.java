package com.wonday.wonbankapi.premium.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PremiumPaymentControlService {

	private final PremiumPaymentControlRepository controls;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public void bindForPayment(PremiumPaymentRequest request) {
		PremiumPaymentControl control = lock(request);

		try {
			control.bindAttempt(request.attemptNumber(), request.externalMemberId(), request.amount(),
				request.grantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict();
		}

		controls.flush();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public PremiumPaymentControl lock(PremiumPaymentRequest request) {
		Objects.requireNonNull(request, "보험료 수납 요청이 필요합니다.");

		Optional<PremiumPaymentControl> existing = controls.findForUpdateByContractIdAndInstallmentNumber(
			request.contractId(), request.installmentNumber());

		PremiumPaymentControl control;

		if (existing.isPresent()) {
			control = existing.get();

			// 같은 요청 영속성 컨텍스트에 이전 값이 남아 있을 수 있다.
			entityManager.refresh(control, LockModeType.PESSIMISTIC_WRITE);
		} else {
			control = PremiumPaymentControl.create(request.contractId(), request.installmentNumber(),
				request.externalMemberId(), request.amount(), nowUtc(), request.honeyAmount());

			// 최초 INSERT의 유일성 제약으로 동시 생성을 직렬화한다.
			// 생성 경합으로 실패하면 현재 트랜잭션을 롤백해야 한다.
			control = controls.saveAndFlush(control);
		}

		if (!control.getExternalMemberId().equals(request.externalMemberId())
			|| control.getAmount() != request.amount() || control.getHoneyAmount() != request.honeyAmount()) {
			throw conflict();
		}

		return control;
	}

	private ResponseStatusException conflict() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "보험료 출금 시도 또는 기존 요청 정보가 일치하지 않습니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}
}