package com.wonday.insurance.member;

import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;

interface MemberRepository extends JpaRepository<Member, Long> {

	Optional<Member> findByLoginId(String loginId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(value = """
		insert into member (login_id, password_hash, name, role, nationality_type)
		values (:loginId, :passwordHash, :name, 'ADMIN', 'DOMESTIC')
		on duplicate key update id = id
		""", nativeQuery = true)
	void ensureInitialAdmin(@Param("loginId") String loginId, @Param("passwordHash") String passwordHash, @Param("name") String name);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from Member m where m.loginId = :loginId")
	Optional<Member> findInitialAdminForUpdate(@Param("loginId") String loginId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(value = """
		insert into member (login_id, password_hash, name, role, nationality_type)
		values (:loginId, :passwordHash, '시연 관리자', 'DEMO_ADMIN', 'DOMESTIC')
		on duplicate key update role = case when password_hash = :passwordHash and role in ('ADMIN','DEMO_ADMIN') then 'DEMO_ADMIN' else role end
		""", nativeQuery = true)
	void ensureDemoAdmin(@Param("loginId") String loginId, @Param("passwordHash") String passwordHash);

	// 원격 호출 전 사전 검사는 엔티티를 영속성 컨텍스트에 남기지 않는다. 저장 시 잠금 조회로 최신 상태를 읽는다.
	@Query("select m.role as role, m.loginId as loginId, m.nationalityType as nationalityType from Member m where m.id = :id")
	Optional<EnrollmentProfile> findEnrollmentProfile(@Param("id") long id);

	interface EnrollmentProfile {
		MemberRole getRole();
		String getLoginId();
		NationalityType getNationalityType();
	}

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select m from Member m where m.id = :id")
	Optional<Member> findForEnrollment(@Param("id") long id);
}
