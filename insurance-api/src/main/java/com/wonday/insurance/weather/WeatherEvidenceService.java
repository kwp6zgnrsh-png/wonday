package com.wonday.insurance.weather;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Read-only evidence. Never calls the provider, normalizes, or fabricates intermediate log stages. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class WeatherEvidenceService {
    private final MemberAccessService members;
    private final GyeonggiStations scope;
    private final JdbcTemplate jdbc;
    private final WeatherCollectionRepository collections;
    private final WeatherObservationParser parser;
    private final ObjectMapper json;
    private final Clock clock;

    public History history(long admin, LocalDate date) {
        members.requireAdmin(admin);
        if (date == null || date.getYear()<1 || date.getYear()>9999 || date.equals(LocalDate.of(1,1,1))
                || date.isAfter(LocalDate.ofInstant(clock.instant(),ZoneOffset.ofHours(9))))
            throw new WeatherException(HttpStatus.BAD_REQUEST,"INVALID_WEATHER_DATE","A present or past date is required");
        var codes=List.copyOf(scope.names().keySet());
        var args=new ArrayList<Object>(); args.add(date); args.add(date.minusDays(1)); args.add(date); args.addAll(codes);
        // A station/date job is shared by adjacent rounds. Only this round's preserved
        // request keys and explicitly reused attempt belong to its history.
        var rows=jdbc.query("""
            select distinct a.id,a.job_id,j.station_code,j.observation_date,a.state,a.started_at,a.finished_at,
              a.error_code,a.collection_id,c.observation_count
            from weather_daily_request r
            join weather_collection_job j on j.station_code=r.station_code and j.observation_date=r.observation_date
            join weather_collection_attempt a on a.job_id=j.id
            left join weather_collection c on c.id=a.collection_id
            where r.run_date=? and r.observation_date in (?,?) and r.station_code in (%s)
              and (a.id=r.last_attempt_id
                or (a.requested_by_member_id=r.requested_by_member_id and a.request_key=r.request_key)
                or exists (select 1 from weather_daily_request_key k where k.request_id=r.id
                  and k.requested_by_member_id=a.requested_by_member_id and k.request_key=a.request_key))
            order by a.started_at desc,a.id desc limit 501
            """.formatted(String.join(",",Collections.nCopies(codes.size(),"?"))),
            (rs,i)->new Attempt(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getObject(4,LocalDate.class),rs.getString(5),
                ApiTime.fromUtc(rs.getObject(6,LocalDateTime.class)),ApiTime.fromUtc(rs.getObject(7,LocalDateTime.class)),
                rs.getString(8),rs.getObject(9,Long.class),rs.getObject(10,Integer.class)),args.toArray());
        boolean truncated=rows.size()>500;
        var events=new ArrayList<Event>();
        for (var a:rows.subList(0,Math.min(500,rows.size()))) {
            events.add(new Event(a.id()+":STARTED",a.id(),a.jobId(),a.code(),a.date(),"STARTED",a.startedAt(),null,null,null));
            if (!a.state().equals("RUNNING") && a.finishedAt()!=null)
                events.add(new Event(a.id()+":"+a.state(),a.id(),a.jobId(),a.code(),a.date(),a.state(),a.finishedAt(),a.error(),a.collectionId(),a.count()));
        }
        events.sort(Comparator.comparing(Event::at).thenComparingLong(Event::attemptId).thenComparing(e->e.state().equals("STARTED")?0:1));
        return new History(date,List.copyOf(events),truncated);
    }
    public Observations observations(long admin,long id) {
        members.requireAdmin(admin);
        var source=collections.findById(id).orElseThrow(()->new WeatherException(HttpStatus.NOT_FOUND,"WEATHER_COLLECTION_NOT_FOUND","Weather collection not found"));
        try {
            var pages=json.readValue(source.getPayloadPagesJson(),new TypeReference<List<String>>(){});
            var rows=parser.parseSourceView(source.getStationCode(),source.getObservationDate(),source.getObservationCount(),pages)
                .stream().map(row->new Observation(ApiTime.fromUtc(row.observedAt()),row.sourceObservedAt(),row.temperature(),row.humidity(),row.wind(),row.rainfall(),row.quality()))
                .sorted(Comparator.comparing(Observation::observedAt)).toList();
            return new Observations(WeatherCollectionView.from(source),"rda-source-view-v1",rows);
        } catch (WeatherObservationParser.InvalidSource | tools.jackson.core.JacksonException invalid) {
            throw new WeatherException(HttpStatus.UNPROCESSABLE_ENTITY,"INVALID_WEATHER_OBSERVATION_SOURCE","Archived observations could not be read; inspect the original source");
        }
    }
    private record Attempt(long id,long jobId,String code,LocalDate date,String state,OffsetDateTime startedAt,OffsetDateTime finishedAt,String error,Long collectionId,Integer count) {}
    record Event(String id,long attemptId,long jobId,String stationCode,LocalDate observationDate,String state,OffsetDateTime at,String errorCode,Long collectionId,Integer observationCount) {}
    record History(LocalDate date,List<Event> events,boolean truncated) {}
    record Observation(OffsetDateTime observedAt,String sourceObservedAt,BigDecimal temperatureC,BigDecimal humidityPct,BigDecimal windSpeedMs,BigDecimal rainfallMm,Map<String,String> quality) {}
    record Observations(WeatherCollectionView collection,String parserVersion,List<Observation> observations) {}
}
