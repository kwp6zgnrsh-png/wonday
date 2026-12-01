package com.wonday.insurance.weather;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.REQUIRES_NEW)
class WeatherNormalizationQueue {
	private final JdbcTemplate jdbc;
	private final Clock clock;
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public List<Long> due() {
		// 최신 ID를 우선하지 않는다. 최초 수집 시각·재시도 예정 시각이 오래된 순서로 처리한다.
		return jdbc.queryForList("""
			select c.id from weather_collection c
			left join weather_normalization_retry r on r.collection_id=c.id and r.normalization_version=?
			where not exists (select 1 from weather_collection_normalization n where n.collection_id=c.id and n.normalization_version=?)
			and (r.collection_id is null or r.next_attempt_at<=?)
			order by coalesce(r.next_attempt_at,c.collected_at),c.id limit 20
			""", Long.class, WeatherObservationParser.VERSION, WeatherObservationParser.VERSION, now());
	}
	public Ticket claim(long id) {
		var now=now();
		// INSERT ... SELECT도 MySQL에서 원본의 공유 잠금을 기다릴 수 있으므로 VALUES로만 기록한다.
		jdbc.update("""
			insert into weather_normalization_retry(collection_id,normalization_version,next_attempt_at)
			values (?,?,?)
			on duplicate key update collection_id=collection_id
			""", id,WeatherObservationParser.VERSION,now);
		// 선점을 먼저 커밋한다. 다른 서버의 중복 선점을 막고, 중단된 실행은 2분 뒤 다시 처리한다.
		int claimed=jdbc.update("""
			update weather_normalization_retry r set attempt_count=attempt_count+1,last_attempt_at=?,next_attempt_at=?
			where collection_id=? and normalization_version=? and completed_at is null and next_attempt_at<=?
			and not exists (select 1 from weather_collection_normalization n where n.collection_id=r.collection_id and n.normalization_version=r.normalization_version)
			""", now,now.plusMinutes(2),id,WeatherObservationParser.VERSION,now);
		return claimed==0 ? null : new Ticket(id,jdbc.queryForObject("select attempt_count from weather_normalization_retry where collection_id=? and normalization_version=?",
			Integer.class,id,WeatherObservationParser.VERSION));
	}
	public void failed(Ticket ticket, String code) {
		// 원본 저장 롤백 뒤 별도 트랜잭션에서 기록한다. 이미 완료된 처리를 늦은 오류가 다시 열지 않는다.
		jdbc.update("""
			update weather_normalization_retry set storage_failure_count=storage_failure_count+1,
			next_attempt_at=?,last_error_code=?
			where collection_id=? and normalization_version=? and attempt_count=? and completed_at is null
			""",now().plusMinutes(1),code,ticket.collectionId(),WeatherObservationParser.VERSION,ticket.attempt());
	}
	private LocalDateTime now() {return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);}
	record Ticket(long collectionId,int attempt) {}
}
