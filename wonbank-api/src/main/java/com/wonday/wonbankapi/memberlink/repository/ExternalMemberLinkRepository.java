package com.wonday.wonbankapi.memberlink.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import jakarta.persistence.LockModeType;

public interface ExternalMemberLinkRepository extends JpaRepository<ExternalMemberLink, Long> {

	Optional<ExternalMemberLink> findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode serviceCode,
		String externalMemberId);

	List<ExternalMemberLink> findByCustomerIdAndRevokedAtIsNullOrderByIdDesc(Long customerId);

	Optional<ExternalMemberLink> findByIdAndCustomerId(Long id, Long customerId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<ExternalMemberLink> findForGrantByIdAndCustomerId(Long id, Long customerId);

	Optional<VerificationTarget> findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode serviceCode,
		String externalMemberId);

	interface VerificationTarget {

		Long getId();

		Long getCustomerId();
	}
}