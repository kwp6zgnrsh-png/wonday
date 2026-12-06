package com.wonday.insurance.premium;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumBillCreationService {

	private final MemberAccessService members;
	private final PremiumBillingSourceReader sources;
	private final PremiumBillingTermsParser termsParser;
	private final PremiumBillRepository bills;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public List<PremiumBill> createIfAbsent(long memberId, long contractId) {
		if (contractId <= 0) {
			throw new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_CONTRACT_ID", "보험 계약 ID를 확인해 주세요.");
		}

		// 계약 가입과 동일하게 회원부터 잠근다.
		members.lockWorker(memberId);

		// 잠금 조회에서 이전 회원 엔티티를 읽었을 가능성을 고려해
		// 현재 역할을 DTO 조회로 다시 확인한다.
		members.requireWorker(memberId);

		lockOwnedContract(memberId, contractId);

		List<PremiumBill> existing = bills.findByContractIdOrderByInstallmentNumberAsc(contractId);

		if (!existing.isEmpty()) {
			validateExistingSchedule(existing);

			// 상품 조건이 나중에 바뀌어도 이미 확정된 청구는 변경하지 않는다.
			return List.copyOf(existing);
		}

		PremiumBillingSource source = sources.read(memberId, contractId);

		validateCreationAllowed(source);

		PremiumBillingTerms terms = termsParser.parse(source.premiumTerms());

		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(source.acceptedAtUtc(), terms);

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		List<PremiumBill> created = new ArrayList<>(schedule.size());

		for (PremiumBillScheduleItem item : schedule) {
			created.add(PremiumBill.create(contractId, item, nowUtc));
		}

		// 12개 청구를 같은 트랜잭션에서 저장한다.
		List<PremiumBill> saved = bills.saveAllAndFlush(created);

		return List.copyOf(saved);
	}

	private void lockOwnedContract(long memberId, long contractId) {
		// 계약 Entity는 contract 패키지 내부 타입이므로
		// JPQL로 조회·잠금하고 필드 값은 SourceReader의 DTO로 읽는다.
		List<Object> owned = entityManager.createQuery("""
				select contract
				from InsuranceContract contract
				where contract.id = :contractId
				  and contract.memberId = :memberId
				""", Object.class)
			.setParameter("contractId", contractId)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (owned.isEmpty()) {
			throw new PremiumBillingException(HttpStatus.NOT_FOUND, "CONTRACT_NOT_FOUND", "본인의 보험 계약을 찾을 수 없습니다.");
		}
	}

	private void validateCreationAllowed(PremiumBillingSource source) {
		if (!"ACTIVE".equals(source.status()) || !source.termsAccepted()) {
			throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_BILL_CREATION_NOT_ALLOWED",
				"보험료 청구를 생성할 수 없는 계약입니다.");
		}
	}

	private void validateExistingSchedule(List<PremiumBill> existing) {
		if (existing.size() != 12) {
			throw incompleteSchedule();
		}

		for (int index = 0; index < existing.size(); index++) {
			PremiumBill bill = existing.get(index);

			entityManager.refresh(bill);

			if (bill.getInstallmentNumber() != index + 1) {
				throw incompleteSchedule();
			}
		}
	}

	private PremiumBillingException incompleteSchedule() {
		return new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_BILL_SCHEDULE_INCOMPLETE",
			"기존 보험료 청구 일정이 불완전합니다. 관리자 확인이 필요합니다.");
	}
}