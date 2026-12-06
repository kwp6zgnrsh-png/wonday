package com.wonday.wonbankapi.payout.service;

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

import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.entity.ClaimPayoutControl;
import com.wonday.wonbankapi.payout.repository.ClaimPayoutControlRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ClaimPayoutControlService {

	private final ClaimPayoutControlRepository controls;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.MANDATORY)
	public void bindForPayment(ClaimPayoutRequest request) {
		ClaimPayoutControl control = lock(request);

		try {
			control.bindAttempt(request.attemptNumber(), request.externalMemberId(), request.amount(),
				request.grantRef(), nowUtc());
		} catch (IllegalArgumentException | IllegalStateException exception) {
			throw conflict();
		}

		controls.flush();
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public ClaimPayoutControl lock(ClaimPayoutRequest request) {
		Objects.requireNonNull(request, "지급 요청이 필요합니다.");

		Optional<ClaimPayoutControl> existing = controls.findForUpdateByPayoutId(request.payoutId());

		ClaimPayoutControl control;

		if (existing.isPresent()) {
			control = existing.orElseThrow();

			entityManager.refresh(control, LockModeType.PESSIMISTIC_WRITE);
		} else {
			control = ClaimPayoutControl.create(request.payoutId(), request.externalMemberId(), request.amount(),
				nowUtc());

			// 동시 최초 생성은 UNIQUE 제약으로 직렬화한다.
			// 충돌 시 현재 트랜잭션 전체를 롤백한다.
			control = controls.saveAndFlush(control);
		}

		if (!control.getExternalMemberId().equals(request.externalMemberId())
			|| control.getAmount() != request.amount()) {

			throw conflict();
		}

		return control;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private ResponseStatusException conflict() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "보험금 지급 시도 또는 기존 요청 정보가 일치하지 않습니다.");
	}
}