package com.wonday.insurance.member;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 엔티티 전체 대신 조회용 projection으로 읽어 암호화된 식별번호도 조회 대상에서 제외한다. */
interface AdminCustomerRepository extends Repository<Member, Long> {
	String CUSTOMER = "select m.id as id, m.name as name, m.nationalityType as nationalityType, m.phone as phone from Member m ";
	@Query(CUSTOMER + """
		where m.role = com.wonday.insurance.member.MemberRole.WORKER
		and (:name is null or locate(:name, m.name) > 0)
		and (:memberId is null or m.id=:memberId) and (:beforeId is null or m.id<:beforeId) order by m.id desc
		""")
	List<CustomerRow> list(@Param("name") String name, @Param("memberId") Long memberId, @Param("beforeId") Long beforeId, Pageable page);
	@Query(CUSTOMER + "where m.role = com.wonday.insurance.member.MemberRole.WORKER and m.id=:memberId")
	Optional<CustomerRow> customer(@Param("memberId") long memberId);
	@Query("""
		select l.workerId as workerId, l.consentVersion as consentVersion, l.consentedAt as consentedAt
		from PlatformLink l where l.memberId=:memberId and l.revokedAt is null
		""")
	Optional<LinkRow> link(@Param("memberId") long memberId);
	@Query("""
		select c.id as id, c.memberId as memberId, c.productVersionId as productVersionId,
		p.name as productName, v.versionNo as productVersionNo, c.status as status,
		c.acceptedAt as acceptedAt, c.coverageFrom as coverageFrom, c.coverageTo as coverageTo
		from InsuranceContract c join ProductVersion v on v.id=c.productVersionId join v.product p
		where c.memberId=:memberId and (:beforeId is null or c.id<:beforeId) order by c.id desc
		""")
	List<ContractRow> contracts(@Param("memberId") long memberId, @Param("beforeId") Long beforeId, Pageable page);
	interface CustomerRow { long getId(); String getName(); NationalityType getNationalityType(); String getPhone(); }
	interface LinkRow { Long getWorkerId(); String getConsentVersion(); LocalDateTime getConsentedAt(); }
	interface ContractRow {
		long getId(); long getMemberId(); long getProductVersionId(); String getProductName(); int getProductVersionNo(); String getStatus();
		LocalDateTime getAcceptedAt(); LocalDateTime getCoverageFrom(); LocalDateTime getCoverageTo();
	}
}
