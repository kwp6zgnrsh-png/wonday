package com.wonday.insurance.claim;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** 집계는 DB에서 수행한다. 회원 엔티티·약관·근무 약정·원본 JSON을 읽지 않는다. */
interface AdminDashboardRepository extends Repository<ClaimCase, Long> {
	@Query("select count(m) from Member m where m.role=com.wonday.insurance.member.MemberRole.WORKER")
	long customers();
	// 관리자 계약 목록과 같은 보장 시작·종료 경계를 사용하고 저장된 상태는 고치지 않는다.
	String CONTRACT_STATUS = """
		case when i.status='ACTIVE' and i.coverageTo<=:now then 'EXPIRED'
		when i.status='ACTIVE' and i.coverageFrom>:now then 'PENDING' else i.status end
		""";
	@Query("select " + CONTRACT_STATUS + " as status, count(i) as count " + """
		from InsuranceContract i join Member m on m.id=i.memberId
		join ProductVersion v on v.id=i.productVersionId join v.product p
		group by
		""" + CONTRACT_STATUS + " order by status")
	List<StatusRow> contracts(@Param("now") LocalDateTime now);
	// 보상 목록과 동일한 소유 관계 검사로 집계해 소유·근무가 불일치하는 행을 포함하지 않는다.
	@Query("select c.status as status, count(c) as count " + AdminClaimRepository.RELATIONS + " group by c.status order by c.status")
	List<StatusRow> claims();
	// DB 세션 시간대에 의존하지 않고 저장된 UTC 시각에 9시간을 더해 업무 날짜로 묶는다.
	String WORK_DATE = "cast(timestampadd(hour,9,c.openedAt) as LocalDate)";
	@Query("select " + WORK_DATE + " as date, count(c) as count " + AdminClaimRepository.RELATIONS
		+ " and c.openedAt>=:from and c.openedAt<:to group by " + WORK_DATE + " order by date")
	List<DayRow> days(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
	interface StatusRow { String getStatus(); long getCount(); }
	interface DayRow { LocalDate getDate(); long getCount(); }
}
