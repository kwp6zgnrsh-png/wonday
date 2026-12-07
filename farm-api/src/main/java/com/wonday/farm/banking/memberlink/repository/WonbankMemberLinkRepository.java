package com.wonday.farm.banking.memberlink.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface WonbankMemberLinkRepository extends JpaRepository<WonbankMemberLink, Long> {

	Optional<WonbankMemberLink> findByMemberId(long memberId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WonbankMemberLink> findLockedByMemberId(long memberId);
}