package com.wonday.insurance.assessment;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/* kwp6zgnrsh */
interface WeatherAssessmentObservationRepository extends Repository<WeatherAssessmentObservation, Long> {

	@Query("""
		select source.id
		from WeatherCollection source
		join WeatherAssessmentNormalization normalization
		    on normalization.collectionId = source.id
		where source.stationCode = :stationCode
		  and source.observationDate = :observationDate
		  and normalization.normalizationVersion = :version
		  and normalization.state = 'SUCCEEDED'
		order by source.id desc
		""")
	List<Long> findSuccessfulSourceIds(@Param("stationCode") String stationCode,
		@Param("observationDate") LocalDate observationDate, @Param("version") String version, Pageable pageable);

	List<WeatherAssessmentObservation> findByStationIdAndSourceCollectionIdInAndNormalizationVersionAndObservedAtBetweenOrderByObservedAtAscIdAsc(
		long stationId, Collection<Long> sourceCollectionIds, String normalizationVersion, LocalDateTime startAt,
		LocalDateTime endAt);
}