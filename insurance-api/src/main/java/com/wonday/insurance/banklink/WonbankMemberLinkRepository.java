package com.wonday.insurance.banklink;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WonbankMemberLinkRepository extends JpaRepository<WonbankMemberLink, Long> {

	Optional<WonbankMemberLink> findByMemberId(long memberId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankMemberLink> findLockedByMemberId(long memberId);

	Optional<WonbankMemberLink> findByWonbankLinkId(long wonbankLinkId);

	@Query("""
		select new com.wonday.insurance.banklink.WonbankMemberSource(
		    member.id,
		    member.name,
		    member.role,
		    member.phone,
		    member.nationalityType,
		    member.identityType,
		    member.identityNumberCiphertext
		)
		from Member member
		where member.id = :memberId
		""")
	Optional<WonbankMemberSource> findMemberSource(@Param("memberId") long memberId);
}