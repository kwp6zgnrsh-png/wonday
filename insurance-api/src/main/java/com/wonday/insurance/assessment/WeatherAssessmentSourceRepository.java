package com.wonday.insurance.assessment;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/* kwp6zgnrsh */
interface WeatherAssessmentSourceRepository
	extends Repository<WeatherAssessmentJob, Long> {

	@Query("""
		select new com.wonday.insurance.assessment.WeatherAssessmentClaimSource(
		    claim.id,
		    contract.id,
		    contract.memberId,
		    claim.assignmentId,
		    event.id,
		    claim.status,
		    event.eventType,
		    event.reasonCode,
		    event.occurredAt,
		    claim.workSnapshot,
		    event.sourcePayload,
		    selection.stationId,
		    station.provider,
		    station.stationCode
		)
		from ClaimCase claim
		join InsuranceContract contract
		    on contract.id = claim.contractId
		join PlatformWorkEvent event
		    on event.id = claim.triggerEventId
		join PlatformLink link
		    on link.id = event.platformLinkId
		left join ClaimWeatherStation selection
		    on selection.claimCaseId = claim.id
		left join WeatherStation station
		    on station.id = selection.stationId
		where claim.id = :claimCaseId
		  and contract.memberId = link.memberId
		  and claim.assignmentId = event.assignmentId
		""")
	Optional<WeatherAssessmentClaimSource> findClaimSource(
		@Param("claimCaseId") long claimCaseId
	);
}