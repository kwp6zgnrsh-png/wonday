package com.wonday.insurance.weather;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Reuse only archived successful requests whose timestamps cover this work-day input window.
 * Missing variable values remain missing; this is not a model quality or payout approval. */
@Service
@RequiredArgsConstructor
class WeatherSourceReuse {
    private final JdbcTemplate jdbc;
    private final WeatherCollectionRepository collections;
    private final WeatherObservationParser parser;
    private final ObjectMapper json;
    @Transactional(readOnly=true)
    public Optional<Source> find(String code, LocalDate observationDate, LocalDate runDate) {
        var candidates=jdbc.query("""
            select a.job_id,a.id,a.collection_id from weather_collection_attempt a
            join weather_collection_job j on j.id=a.job_id
            join weather_collection c on c.id=a.collection_id
            where j.station_code=? and j.observation_date=? and a.state='SUCCEEDED'
              and c.observation_count>0
            order by a.id desc limit 20
            """,(rs,i)->new Source(rs.getLong(1),rs.getLong(2),rs.getLong(3)),code,observationDate);
        for(var candidate:candidates) {
            var source=collections.findById(candidate.collectionId()).orElse(null);
            if(source==null)continue;
            try {
                var pages=json.readValue(source.getPayloadPagesJson(),new TypeReference<List<String>>(){});
                var rows=parser.parseSourceView(code,observationDate,source.getObservationCount(),pages);
                var times=new HashSet<LocalDateTime>();rows.forEach(r->times.add(r.observedAt()));
                // R1 needs the previous day from 08:00; R1/R2 use work until 17:00.
                // 00:00 can be labelled 24:00 on the previous source. No invented zero rain.
                var start=observationDate.atTime(observationDate.equals(runDate)?LocalTime.of(0,10):LocalTime.of(8,0));
                var end=observationDate.atTime(observationDate.equals(runDate)?LocalTime.of(17,0):LocalTime.of(23,50));
                boolean complete=true;
                for(var at=start;!at.isAfter(end);at=at.plusMinutes(10))
                    if(!times.contains(at.atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime())) {complete=false;break;}
                if(complete)return Optional.of(candidate);
            } catch(WeatherObservationParser.InvalidSource | tools.jackson.core.JacksonException invalid) {
                // Retain unreadable/partial originals; they are not cache hits.
            }
        }
        return Optional.empty();
    }
    record Source(long jobId,long attemptId,long collectionId) {}
}
