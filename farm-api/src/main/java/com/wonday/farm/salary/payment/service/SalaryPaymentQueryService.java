package com.wonday.farm.salary.payment.service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.salary.payment.dto.SalaryPaymentResponse;
import com.wonday.farm.salary.payment.entity.SalaryPayment;
import com.wonday.farm.salary.payment.repository.SalaryPaymentRepository;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@Service
public class SalaryPaymentQueryService {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private final SalaryPaymentRepository payments;
	private final EntityManager entityManager;

	public SalaryPaymentQueryService(SalaryPaymentRepository payments, EntityManager entityManager) {
		this.payments = payments;
		this.entityManager = entityManager;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ, readOnly = true)
	public SalaryPaymentResponse findMine(long memberId, long workAssignmentId) {
		if (memberId <= 0) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "농업 로그인이 필요합니다.");
		}

		if (workAssignmentId <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "근로배정 ID를 확인해 주세요.");
		}

		SalaryPayment payment = payments.findOwnedByWorkAssignmentId(memberId, workAssignmentId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "조회 가능한 급여 지급 건이 없습니다."));

		entityManager.refresh(payment);

		return new SalaryPaymentResponse(payment.getId(), payment.getWorkAssignmentId(), payment.getAmount(),
			payment.getCurrency(), payment.getStatus(), toKoreaTime(payment.getWorkCompletedAtUtc()),
			toNullableKoreaTime(payment.getRequestedAt()), toNullableKoreaTime(payment.getPaidAt()));
	}

	private static OffsetDateTime toKoreaTime(LocalDateTime value) {
		return value.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KOREA_OFFSET);
	}

	private static @Nullable OffsetDateTime toNullableKoreaTime(@Nullable LocalDateTime value) {
		return value == null ? null : toKoreaTime(value);
	}
}