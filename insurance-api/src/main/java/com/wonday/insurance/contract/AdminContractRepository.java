package com.wonday.insurance.contract;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 목록에는 약관·회원 엔티티를 읽지 않고, 필요한 열만 projection으로 조회한다. */
interface AdminContractRepository extends Repository<InsuranceContract, Long> {
	// 상태 필터와 화면 표시가 같은 기준을 사용한다. 보장 종료 시각은 보장 기간에서 제외한다.
	String STATUS = """
		case when c.status='ACTIVE' and c.coverageTo<=:now then 'EXPIRED'
		when c.status='ACTIVE' and c.coverageFrom>:now then 'PENDING' else c.status end
		""";
	String SUMMARY = """
		select c.id as id, c.memberId as memberId, m.name as memberName, c.productVersionId as productVersionId,
		p.productCode as productCode, p.name as productName, v.versionNo as productVersionNo,
		c.acceptedAt as acceptedAt, c.coverageFrom as coverageFrom, c.coverageTo as coverageTo,
		""" + STATUS + " as status ";
	String RELATIONS = "from InsuranceContract c join Member m on m.id=c.memberId join ProductVersion v on v.id=c.productVersionId join v.product p ";
	@Query(SUMMARY + RELATIONS + """
		where (:name is null or locate(:name,m.name)>0) and (:memberId is null or c.memberId=:memberId)
		and (:contractId is null or c.id=:contractId) and (:beforeId is null or c.id<:beforeId)
		and (:status is null or (
		""" + STATUS + ")=:status) order by c.id desc")
	List<SummaryRow> list(@Param("name") String name, @Param("memberId") Long memberId, @Param("contractId") Long contractId,
		@Param("status") String status, @Param("beforeId") Long beforeId, @Param("now") LocalDateTime now, Pageable page);
	// 가입한 productVersionId의 약관을 읽는다. 최신 판매 버전으로 바꿔 조회하지 않는다.
	@Query(SUMMARY + ", v.termsText as termsText " + RELATIONS + "where c.id=:contractId")
	Optional<DetailRow> detail(@Param("contractId") long contractId, @Param("now") LocalDateTime now);
	interface SummaryRow {
		long getId(); long getMemberId(); String getMemberName(); long getProductVersionId(); String getProductCode(); String getProductName();
		int getProductVersionNo(); String getStatus(); LocalDateTime getAcceptedAt(); LocalDateTime getCoverageFrom(); LocalDateTime getCoverageTo();
	}
	interface DetailRow extends SummaryRow { String getTermsText(); }
}
