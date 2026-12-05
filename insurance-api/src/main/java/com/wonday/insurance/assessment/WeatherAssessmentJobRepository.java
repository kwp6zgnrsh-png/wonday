package com.wonday.insurance.assessment;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
interface WeatherAssessmentJobRepository
	extends JpaRepository<WeatherAssessmentJob, Long> {

	Optional<WeatherAssessmentJob> findByRequestId(String requestId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<WeatherAssessmentJob> findWithLockById(Long id);

	Optional<WeatherAssessmentJob>
	findFirstByClaimCaseIdAndRequestIdIsNotNullOrderByIdDesc(
		long claimCaseId);
}