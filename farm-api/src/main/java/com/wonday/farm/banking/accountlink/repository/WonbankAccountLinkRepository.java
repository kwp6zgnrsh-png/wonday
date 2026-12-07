package com.wonday.farm.banking.accountlink.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface WonbankAccountLinkRepository extends JpaRepository<WonbankAccountLink, Long> {

	Optional<WonbankAccountLink> findByMemberIdAndPurpose(long memberId, Purpose purpose);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankAccountLink> findLockedByMemberIdAndPurpose(long memberId, Purpose purpose);

	List<WonbankAccountLink> findByMemberIdOrderByPurposeAsc(long memberId);
}