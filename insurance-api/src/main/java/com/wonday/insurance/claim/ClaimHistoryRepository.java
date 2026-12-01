package com.wonday.insurance.claim;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

interface ClaimHistoryRepository extends JpaRepository<ClaimHistory, Long> {
	Optional<ClaimHistory> findFirstByClaimCaseIdAndActionAndToStatusOrderByIdDesc(long claimCaseId, String action, String toStatus);
}
