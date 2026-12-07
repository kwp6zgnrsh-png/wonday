package com.wonday.insurance.claim;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

interface ClaimRepository extends JpaRepository<ClaimCase, Long> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from ClaimCase c where c.id=:id")
	Optional<ClaimCase> lockById(long id);

	Optional<ClaimCase> findByContractIdAndAssignmentId(long contractId, long assignmentId);

	// 계약과 원본 이벤트의 회원 소유권을 모두 확인한다. 동의를 철회해도 본인의 과거 접수는 조회할 수 있다.
	@Query("""
		select c.id as id, c.contractId as contractId, p.name as productName,
		  c.assignmentId as assignmentId, c.status as status, c.openedVia as openedVia,
		  c.openedAt as openedAt, c.updatedAt as updatedAt, c.workSnapshot as workSnapshot,
		  e.sourceChangeId as sourceChangeId, e.sourceVersion as sourceVersion,
		  e.eventType as eventType, e.reasonCode as reasonCode, e.reasonDetail as reasonDetail,
		  e.occurredAt as occurredAt
		from ClaimCase c join InsuranceContract i on i.id = c.contractId
		join ProductVersion v on v.id = i.productVersionId join v.product p
		join PlatformWorkEvent e on e.id = c.triggerEventId
		join PlatformLink l on l.id = e.platformLinkId
		where i.memberId = :memberId and l.memberId = :memberId
		  and (:claimId is null or c.id = :claimId)
		order by c.id desc
		""")
	List<ClaimRow> findOwned(long memberId, Long claimId);

	@Query("""
		select c.id as id, c.contractId as contractId, p.name as productName,
		  c.assignmentId as assignmentId, c.status as status, c.openedVia as openedVia,
		  c.openedAt as openedAt, c.updatedAt as updatedAt, c.workSnapshot as workSnapshot,
		  e.sourceChangeId as sourceChangeId, e.sourceVersion as sourceVersion,
		  e.eventType as eventType, e.reasonCode as reasonCode, e.reasonDetail as reasonDetail,
		  e.occurredAt as occurredAt
		from ClaimCase c join InsuranceContract i on i.id = c.contractId
		join ProductVersion v on v.id = i.productVersionId join v.product p
		join PlatformWorkEvent e on e.id = c.triggerEventId
		join PlatformLink l on l.id = e.platformLinkId
		where i.memberId = :memberId and l.memberId = :memberId
		  and (:beforeClaimId is null or c.id < :beforeClaimId)
		order by c.id desc
		""")
	List<ClaimRow> findOwnedConsultation(long memberId, Long beforeClaimId, org.springframework.data.domain.Pageable pageable);

	interface ClaimRow {
		long getId();
		long getContractId();
		String getProductName();
		long getAssignmentId();
		String getStatus();
		String getOpenedVia();
		LocalDateTime getOpenedAt();
		LocalDateTime getUpdatedAt();
		String getWorkSnapshot();
		long getSourceChangeId();
		String getSourceVersion();
		String getEventType();
		String getReasonCode();
		String getReasonDetail();
		LocalDateTime getOccurredAt();
	}
}
