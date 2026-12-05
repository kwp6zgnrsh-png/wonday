package com.wonday.insurance.assessment;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/* kwp6zgnrsh */
interface WeatherRiskAssessmentRepository extends JpaRepository<WeatherRiskAssessment, Long> {

	@Query("""
		select coalesce(max(assessment.revisionNo), 0)
		from WeatherRiskAssessment assessment
		where assessment.claimCaseId = :claimCaseId
		""")
	int findLatestRevisionNo(@Param("claimCaseId") long claimCaseId);
}