package com.wonday.insurance.weather;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class WeatherObservationNormalizer {
	private final WeatherCollectionRepository collections;
	private final WeatherObservationParser parser;
	private final JdbcTemplate jdbc;
	private final ObjectMapper json;
	private final MemberAccessService members;
	private final Clock clock;

	@Transactional(readOnly = true)
	public Status status(long memberId, long collectionId) {
		members.requireAdmin(memberId); required(collectionId); return stored(collectionId);
	}
	@Transactional
	public Status retry(long memberId, long collectionId) {
		members.lockAdmin(memberId); return process(collectionId, true);
	}
	@Transactional
	public Status normalize(long collectionId) { return process(collectionId, false); }

	private Status process(long id, boolean retryFailed) {
		// 원본 행이 공통 잠금이다. 다른 관리자·서버의 동일 원본 변환을 직렬화한다.
		WeatherCollection source;
		try {source=collections.lockById(id).orElseThrow(WeatherObservationNormalizer::notFound);}
		catch (org.springframework.dao.QueryTimeoutException | org.springframework.dao.PessimisticLockingFailureException timeout) {
			throw new WeatherException(HttpStatus.SERVICE_UNAVAILABLE,"WEATHER_OBSERVATION_LOCK_TIMEOUT","Weather observation source is busy; retry later");
		}
		var old = stored(id);
		if (old.state().equals("SUCCEEDED") || old.state().equals("FAILED") && !retryFailed) {completeRetry(id);return old;}
		List<WeatherObservationParser.Row> rows;
		try {
			List<String> pages;
			try { pages = json.readValue(source.getPayloadPagesJson(), new TypeReference<List<String>>() {}); }
			catch (tools.jackson.core.JacksonException invalid) { throw new WeatherObservationParser.InvalidSource(); }
			rows = parser.parse(source.getStationCode(), source.getObservationDate(), source.getObservationCount(), pages);
		} catch (WeatherObservationParser.InvalidSource invalid) { return finish(id, "FAILED", 0, "INVALID_WEATHER_OBSERVATION_SOURCE"); }
		var stations = jdbc.queryForList("select id from weather_station where provider='RDA' and station_code=?", Long.class, source.getStationCode());
		if (stations.size() != 1) return finish(id, "FAILED", 0, "WEATHER_OBSERVATION_STATION_NOT_FOUND");
		// 전체 검증 뒤 한 트랜잭션으로 저장한다. DB 실패 시 일부 관측이나 성공 상태가 남지 않는다.
		for (var row : rows) jdbc.update("""
			insert into weather_observation (station_id, observed_at, temperature_c, humidity_pct, wind_speed_ms, rainfall_mm,
			quality_status, collected_at, source_collection_id, source_observation_date, source_observed_at, normalization_version, value_quality_json)
			values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, cast(? as json))
			""", stations.getFirst(), row.observedAt(), row.temperature(), row.humidity(), row.wind(), row.rainfall(), row.qualityStatus(),
			source.getCollectedAt(), id, source.getObservationDate(), row.sourceObservedAt(), WeatherObservationParser.VERSION, encode(row.quality()));
		return finish(id, "SUCCEEDED", rows.size(), null);
	}
	private Status finish(long id, String state, int count, String error) {
		var at = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
		jdbc.update("""
			insert into weather_collection_normalization(collection_id,normalization_version,state,row_count,error_code,normalized_at)
			values(?,?,?,?,?,?) on duplicate key update state=values(state),row_count=values(row_count),error_code=values(error_code),normalized_at=values(normalized_at)
			""", id, WeatherObservationParser.VERSION, state, count, error, at);
		completeRetry(id);
		return stored(id);
	}
	private void completeRetry(long id) {
		// 관측값·완료 상태와 같은 트랜잭션이다. 이 트랜잭션이 실패하면 재시도 예약도 완료되지 않는다.
		jdbc.update("update weather_normalization_retry set completed_at=?,next_attempt_at=null,last_error_code=null where collection_id=? and normalization_version=? and completed_at is null",
			LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS),id,WeatherObservationParser.VERSION);
	}
	private Status stored(long id) {
		var retry=jdbc.query("select storage_failure_count,next_attempt_at,last_error_code from weather_normalization_retry where collection_id=? and normalization_version=?",
			(rs,i)->new Retry(rs.getInt("storage_failure_count"),ApiTime.fromUtc(rs.getObject("next_attempt_at",LocalDateTime.class)),rs.getString("last_error_code")),id,WeatherObservationParser.VERSION)
			.stream().findFirst().orElse(new Retry(0,null,null));
		var found = jdbc.query("select * from weather_collection_normalization where collection_id=? and normalization_version=?",
			(rs, i) -> new Status(id, WeatherObservationParser.VERSION, rs.getString("state"), rs.getInt("row_count"),
				rs.getString("error_code"), ApiTime.fromUtc(rs.getObject("normalized_at", LocalDateTime.class)),retry.failures(),null,null), id, WeatherObservationParser.VERSION);
		return found.isEmpty() ? new Status(id, WeatherObservationParser.VERSION, "PENDING", 0, null, null,retry.failures(),retry.nextAt(),retry.error()) : found.getFirst();
	}
	private WeatherCollection required(long id) { return collections.findById(id).orElseThrow(WeatherObservationNormalizer::notFound); }
	private static WeatherException notFound() { return new WeatherException(HttpStatus.NOT_FOUND, "WEATHER_COLLECTION_NOT_FOUND", "Weather collection not found"); }
	private String encode(Object value) {
		try { return json.writeValueAsString(value); }
		catch (tools.jackson.core.JacksonException impossible) { throw new IllegalStateException("Cannot encode weather quality", impossible); }
	}
	private record Retry(int failures, OffsetDateTime nextAt, String error) {}
	record Status(long collectionId, String normalizationVersion, String state, int rowCount, String errorCode, OffsetDateTime normalizedAt,
		int storageFailureCount, OffsetDateTime nextAttemptAt, String lastStorageErrorCode) {}
}
