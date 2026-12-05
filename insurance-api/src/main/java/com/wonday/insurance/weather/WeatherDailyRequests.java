package com.wonday.insurance.weather;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 외부 호출 전 회차를 저장한다. 충돌·서버 재시작 이후에도 같은 키로 결과를 확인하거나 재개한다. */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.REQUIRES_NEW)
class WeatherDailyRequests {
	private final JdbcTemplate jdbc;
	private final Clock clock;
	private final WeatherCollectionJobWriter jobs;
	public void register(long memberId, LocalDate runDate, Collection<String> codes) {
		var now = now();
		for (LocalDate date : List.of(runDate.minusDays(1), runDate)) for (String code : codes) jdbc.update("""
			insert into weather_daily_request(run_date,station_code,observation_date,requested_by_member_id,request_key,state,created_at)
			values (?,?,?,?,?,'PENDING',?) on duplicate key update id=id
			""", runDate, code, date, memberId, WeatherDailyCollection.requestKey(runDate,code,date), now);
		jdbc.update("""
			insert into weather_daily_request_key(request_id,requested_by_member_id,request_key)
			select id,requested_by_member_id,request_key from weather_daily_request where run_date=?
			on duplicate key update request_id=weather_daily_request_key.request_id
			""",runDate);
	}
	public void registerScheduled(long memberId, LocalDate runDate, Collection<String> codes) {
		register(memberId,runDate,codes);
		var cutoff=runDate.atTime(17,30).atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
		if (now().isBefore(cutoff)) return;
		for (String code : codes) {
			var target=jdbc.queryForMap("select id,request_key,state,finished_at from weather_daily_request where run_date=? and station_code=? and observation_date=? for update",runDate,code,runDate);
			String key=(String)target.get("request_key");
			String refreshKey=WeatherDailyCollection.scheduledRequestKey(runDate,code,runDate);
			if (refreshKey.equals(key)) continue;
			// 원본은 동일 내용으로 재사용될 수 있으므로 원본 collected_at 대신 실제 요청 시작 시각을 본다.
			var starts=jdbc.query("select started_at from weather_collection_attempt where requested_by_member_id=? and request_key=?",
				(rs,i)->rs.getObject(1,LocalDateTime.class),memberId,key);
			boolean earlierAttempt=!starts.isEmpty() && starts.getFirst().isBefore(cutoff);
			boolean earlierLegacyResult=starts.isEmpty() && target.get("finished_at") instanceof java.sql.Timestamp finished && finished.toLocalDateTime().isBefore(cutoff);
			if (earlierAttempt || earlierLegacyResult) reset(((Number)target.get("id")).longValue(),refreshKey);
		}
	}
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public List<Request> pending(long memberId) {
		// 아직 검사하지 않은 요청과 오래 기다린 요청을 우선한다. 전날 회차를 오늘 날짜로 다시 만들지 않는다.
		return jdbc.query("""
			select id,run_date,station_code,observation_date,request_key from weather_daily_request
			where requested_by_member_id=? and finished_at is null order by last_checked_at,id limit 100
			""", (rs, i) -> new Request(rs.getLong("id"), rs.getObject("run_date",LocalDate.class), rs.getString("station_code"),
				rs.getObject("observation_date",LocalDate.class),rs.getString("request_key")), memberId);
	}
	public void registerManual(long actorId, long adminId, LocalDate date, Collection<String> codes, boolean retryFailed) {
		// 날짜 행 잠금으로 중복 클릭·다중 관리자의 실패 재개를 직렬화한다.
		jdbc.update("insert into weather_manual_run(run_date,requested_by_member_id,requested_at) values (?,?,?) on duplicate key update run_date=run_date", date, adminId, now());
		jdbc.queryForObject("select run_date from weather_manual_run where run_date=? for update",LocalDate.class,date);
		register(actorId,date,codes);
		if (retryFailed) {
			var active=java.util.Set.copyOf(codes);
			for (var target : jdbc.query("select id,run_date,station_code,observation_date,request_key from weather_daily_request where run_date=? and state='FAILED' for update",
				(rs,i)->new Request(rs.getLong(1),rs.getObject(2,LocalDate.class),rs.getString(3),rs.getObject(4,LocalDate.class),rs.getString(5)),date)) {
				if (active.contains(target.stationCode()) && (target.observationDate().equals(date) || target.observationDate().equals(date.minusDays(1))))
					reset(target.id(),java.util.UUID.randomUUID().toString());
			}
		}
	}
	private void reset(long id, String key) {
		rememberKey(id);
		jdbc.update("""
			update weather_daily_request set request_key=?,state='PENDING',wait_reason=null,last_error_code=null,
			last_job_id=null,last_attempt_id=null,last_checked_at=null,finished_at=null where id=?
			""",key,id);
		rememberKey(id);
	}
	private void rememberKey(long id) {
		// 재시도/예약 갱신으로 키를 교체해도 이 시도가 속한 회차를 잃지 않는다.
		jdbc.update("""
			insert into weather_daily_request_key(request_id,requested_by_member_id,request_key)
			select id,requested_by_member_id,request_key from weather_daily_request where id=?
			on duplicate key update request_id=weather_daily_request_key.request_id
			""",id);
	}
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public List<Request> pendingDate(long memberId, LocalDate date) {
		return jdbc.query("""
			select id,run_date,station_code,observation_date,request_key from weather_daily_request
			where requested_by_member_id=? and run_date=? and finished_at is null order by last_checked_at,id limit 100
			""", (rs,i)->new Request(rs.getLong(1),rs.getObject(2,LocalDate.class),rs.getString(3),rs.getObject(4,LocalDate.class),rs.getString(5)),memberId,date);
	}
	public WeatherCollectionJobWriter.Ticket collectionTicket(long memberId, Request request) {
		return jobs.existingCollection(memberId,request.stationCode(),request.observationDate(),request.requestKey()).orElse(null);
	}
	public void finishRequest(Request request, boolean success, String code, Long jobId, Long attemptId) {
		if (currentKey(request)) finish(request.id(),success,code,jobId,attemptId);
	}
	public void deferRequest(Request request, String reason, String code, Long jobId, Long attemptId) {
		if (currentKey(request)) defer(request.id(),reason,code,jobId,attemptId);
	}
	private boolean currentKey(Request request) {
		var keys=jdbc.query("select request_key from weather_daily_request where id=? for update",(rs,i)->rs.getString(1),request.id());
		return !keys.isEmpty() && keys.getFirst().equals(request.requestKey());
	}
	public void finish(long id, boolean success, String code, Long jobId, Long attemptId) {
		var now = now();
		jdbc.update("""
			update weather_daily_request set state=?,wait_reason=null,last_error_code=?,last_job_id=coalesce(?,last_job_id),last_attempt_id=coalesce(?,last_attempt_id),last_checked_at=?,finished_at=?
			where id=? and finished_at is null
			""", success ? "SUCCEEDED" : "FAILED", code, jobId, attemptId, now, now, id);
	}
	public WeatherCollectionJob.State resolveExcluded(long memberId, Request request) {
		var previous = jobs.existingCollection(memberId, request.stationCode(), request.observationDate(), request.requestKey());
		if (previous.isEmpty()) {
			finish(request.id(), false, "UNSUPPORTED_WEATHER_STATION", null, null);
			return WeatherCollectionJob.State.FAILED;
		}
		var ticket = previous.get();
		if (ticket.state() == WeatherCollectionJob.State.RUNNING) {
			defer(request.id(), "SAME_REQUEST_RUNNING", "WEATHER_COLLECTION_IN_PROGRESS", ticket.jobId(), ticket.attemptId());
		} else {
			finish(request.id(), ticket.state() == WeatherCollectionJob.State.SUCCEEDED, ticket.errorCode(), ticket.jobId(), ticket.attemptId());
		}
		return ticket.state();
	}
	public void defer(long id, String reason, String code, Long jobId, Long attemptId) {
		// 다른 서버가 먼저 완료한 결과를 늦게 도착한 대기 응답이 다시 열지 못하게 한다.
		jdbc.update("""
			update weather_daily_request set state='WAITING',wait_reason=?,last_error_code=?,last_job_id=?,last_attempt_id=?,last_checked_at=?
			where id=? and finished_at is null
			""", reason, code, jobId, attemptId, now(), id);
	}
	private LocalDateTime now() { return LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS); }
	record Request(long id, LocalDate runDate, String stationCode, LocalDate observationDate, String requestKey) {}
}
