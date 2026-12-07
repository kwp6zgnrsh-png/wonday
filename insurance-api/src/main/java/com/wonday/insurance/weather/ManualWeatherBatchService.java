package com.wonday.insurance.weather;

import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.member.WeatherBatchAccountService;
import java.time.*;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class ManualWeatherBatchService {
    private final MemberAccessService members;
    private final WeatherBatchAccountService actor;
    private final GyeonggiStations stations;
    private final WeatherDailyRequests requests;
    private final WeatherProperties properties;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    Progress start(long admin, LocalDate date, boolean retryFailed) {return start(admin,date,retryFailed,false,null);}
    Progress start(long admin, LocalDate date, boolean retryFailed, boolean forceRefresh, String refreshKey) {
        members.requireAdmin(admin); validate(date);
        if(forceRefresh && (retryFailed || refreshKey==null || !refreshKey.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")))
            throw new WeatherException(HttpStatus.BAD_REQUEST,"INVALID_WEATHER_REQUEST_KEY","A UUID refresh key and a single refresh mode are required");
        if (properties.serviceKey() == null || properties.serviceKey().isBlank())
            throw new WeatherException(HttpStatus.SERVICE_UNAVAILABLE, "WEATHER_SERVICE_NOT_CONFIGURED", "Weather service key is required");
        requests.registerManual(actor.memberId(), admin, date, stations.names().keySet(), retryFailed,forceRefresh,forceRefresh?java.util.UUID.fromString(refreshKey).toString():null);
        return progress(admin, date);
    }
    Progress progress(long admin, LocalDate date) {
        members.requireAdmin(admin); validate(date);
        List<Target> targets = jdbc.query("""
            select r.station_code,r.observation_date,
              case when r.finished_at is null and a.state='RUNNING' then 'RUNNING' else r.state end,
              r.wait_reason,r.last_error_code,coalesce(r.last_job_id,a.job_id),coalesce(r.last_attempt_id,a.id),
              (select collection_id from weather_collection_attempt where id=coalesce(r.last_attempt_id,a.id)),r.source_reused
            from weather_daily_request r left join weather_collection_attempt a
              on a.requested_by_member_id=r.requested_by_member_id and a.request_key=r.request_key
            where r.run_date=? and r.observation_date in (?,?) order by r.observation_date,r.station_code
            """, (rs,i) -> new Target(rs.getString(1),rs.getObject(2,LocalDate.class),rs.getString(3),
                rs.getString(4),rs.getString(5),rs.getObject(6,Long.class),rs.getObject(7,Long.class),rs.getObject(8,Long.class),rs.getBoolean(9)), date,date.minusDays(1),date)
            .stream().filter(target->stations.names().containsKey(target.stationCode())).toList();
        int total = stations.names().size() * 2;
        int succeeded = (int)targets.stream().filter(t -> t.state().equals("SUCCEEDED")).count();
        int failed = (int)targets.stream().filter(t -> t.state().equals("FAILED")).count();
        int waiting = (int)targets.stream().filter(t -> t.state().equals("WAITING")).count();
        int pending = total - targets.size() + (int)targets.stream().filter(t -> t.state().equals("PENDING")).count();
        int running = (int)targets.stream().filter(t -> t.state().equals("RUNNING")).count();
        // 현재 수동 수집 범위(23개 관측소×2일)만 집계한다. 제외된 관측소의 과거 이력은 그대로 둔다.
        boolean started = !targets.isEmpty();
        String state = !started ? "NOT_STARTED" : succeeded + failed == total ? (failed == 0 ? "SUCCEEDED" : "COMPLETED_WITH_FAILURES") : "RUNNING";
        return new Progress(date, date.atTime(18,0).atOffset(ZoneOffset.ofHours(9)), state, total, succeeded, failed,
            started ? pending : total, waiting, running, total == 0 ? 0 : (int)Math.round(succeeded * 100.0 / total), targets);
    }
    private void validate(LocalDate date) {
        if (date == null || date.getYear() < 1 || date.getYear() > 9999 || date.equals(LocalDate.of(1,1,1))
                || date.isAfter(LocalDate.ofInstant(clock.instant(), ZoneOffset.ofHours(9))))
            throw new WeatherException(HttpStatus.BAD_REQUEST,"INVALID_WEATHER_DATE","A present or past GMT+9 date is required");
    }
    record Target(String stationCode, LocalDate observationDate, String state, String waitReason,
                  String errorCode, Long jobId, Long attemptId, Long collectionId, boolean sourceReused) {}
    record Progress(LocalDate date, OffsetDateTime asOf, String state, int total, int succeeded, int failed,
                    int pending, int waiting, int running, int successRate, List<Target> targets) {}
}
