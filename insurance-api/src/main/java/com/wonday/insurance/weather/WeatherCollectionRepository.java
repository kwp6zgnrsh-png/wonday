package com.wonday.insurance.weather;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;

interface WeatherCollectionRepository extends JpaRepository<WeatherCollection, Long> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select c from WeatherCollection c where c.id = :id")
	Optional<WeatherCollection> lockById(long id);
	Optional<WeatherCollection> findByStationCodeAndObservationDateAndPayloadSha256(String code, LocalDate date, String hash);
	List<WeatherCollection> findTop100ByStationCodeAndObservationDateOrderByIdDesc(String code, LocalDate date);
}
