package com.wonday.insurance.weather;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import jakarta.persistence.QueryHint;
import jakarta.persistence.LockModeType;

interface WeatherCollectionRepository extends JpaRepository<WeatherCollection, Long> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	// MySQL에서 lock.timeout 힌트가 무시되는 경우를 피하도록 실제 JDBC 쿼리 제한을 적용한다.
	@QueryHints(@QueryHint(name = "jakarta.persistence.query.timeout", value = "2000"))
	@Query("select c from WeatherCollection c where c.id = :id")
	Optional<WeatherCollection> lockById(long id);
	Optional<WeatherCollection> findByStationCodeAndObservationDateAndPayloadSha256(String code, LocalDate date, String hash);
	List<WeatherCollection> findTop100ByStationCodeAndObservationDateOrderByIdDesc(String code, LocalDate date);
}
