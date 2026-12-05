package com.wonday.insurance.assessment;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WeatherAssessmentJobRepository extends JpaRepository<WeatherAssessmentJob, Long> {

	Optional<WeatherAssessmentJob> findByRequestId(String requestId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WeatherAssessmentJob> findWithLockById(Long id);

	Optional<WeatherAssessmentJob> findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(long claimCaseId);

	@Query("""
		select new com.wonday.insurance.assessment.WeatherAssessmentApprovalState(
			job.id,
			job.requestId,
			job.status,
			job.assessmentId,
			job.targetIndex,
			job.resultFingerprint
		)
		from WeatherAssessmentJob job
		where job.claimCaseId = :claimCaseId
		  and job.requestId is not null
		order by job.id desc
		""")
	List<WeatherAssessmentApprovalState> findApprovalStates(@Param("claimCaseId") long claimCaseId, Pageable pageable);
}