package com.wonday.insurance.banklink;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WonbankAccountLinkRepository extends JpaRepository<WonbankAccountLink, Long> {

	Optional<WonbankAccountLink> findByMemberIdAndPurpose(long memberId, Purpose purpose);

	List<WonbankAccountLink> findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(long memberId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankAccountLink> findForUpdateByMemberIdAndPurpose(long memberId, Purpose purpose);
}