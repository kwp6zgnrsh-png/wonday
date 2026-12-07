package com.wonday.insurance.weather;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** Timestamp coverage is a cache condition, not a model quality or payout approval. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly=true)
class WeatherSourceReuse {
    private final JdbcTemplate jdbc;
    private final WeatherCollectionRepository collections;
    private final WeatherObservationParser parser;
    private final ObjectMapper json;

    public Optional<Source> find(String code, LocalDate observationDate, LocalDate runDate) {
        var previous = eligible(code, runDate.minusDays(1), runDate);
        var current = eligible(code, runDate, runDate);
        // Pick a compatible pair; either previous-day 24:00 or current-day 00:00 covers the boundary.
        for (var before : previous) for (var today : current)
            if (before.midnight() || today.midnight())
                return Optional.of(observationDate.equals(runDate) ? today.source() : before.source());
        // Reuse the previous window while the current source is still to be fetched.
        // The current target must then obtain midnight itself; both missing sources never form a cache hit.
        var choices = observationDate.equals(runDate)
            ? current.stream().filter(Candidate::midnight).toList() : previous;
        return choices.stream().findFirst().map(Candidate::source);
    }

    public Optional<Source> findForRequest(String code, LocalDate day, LocalDate runDate, Long companionCollectionId) {
        if (companionCollectionId == null) return find(code, day, runDate);
        // A completed companion target is fixed evidence. Do not borrow midnight from an unselected archive.
        var companionDay = day.equals(runDate) ? runDate.minusDays(1) : runDate;
        boolean companionMidnight = times(companionCollectionId, code, companionDay)
            .contains(toUtc(runDate.atStartOfDay()));
        return eligible(code, day, runDate).stream()
            .filter(candidate -> candidate.midnight() || companionMidnight).findFirst().map(Candidate::source);
    }

    private List<Candidate> eligible(String code, LocalDate day, LocalDate runDate) {
        var sources = jdbc.query("""
            select a.job_id,a.id,a.collection_id from weather_collection_attempt a
            join weather_collection_job j on j.id=a.job_id
            join weather_collection c on c.id=a.collection_id
            where j.station_code=? and j.observation_date=? and a.state='SUCCEEDED'
              and c.observation_count>0
            order by a.id desc limit 20
            """, (rs,i)->new Source(rs.getLong(1),rs.getLong(2),rs.getLong(3)), code,day);
        var eligible = new ArrayList<Candidate>();
        for (var source : sources) {
            var observed = times(source.collectionId(),code,day);
            var start = day.atTime(day.equals(runDate)?LocalTime.of(0,10):LocalTime.of(8,0));
            var end = day.atTime(day.equals(runDate)?LocalTime.of(17,0):LocalTime.of(23,50));
            boolean complete = true;
            for (var at=start; !at.isAfter(end); at=at.plusMinutes(10))
                if (!observed.contains(toUtc(at))) { complete=false; break; }
            if (complete) eligible.add(new Candidate(source,observed.contains(toUtc(runDate.atStartOfDay()))));
        }
        return eligible;
    }

    private Set<LocalDateTime> times(long id, String code, LocalDate day) {
        var source = collections.findById(id).orElse(null);
        if (source == null) return Set.of();
        try {
            var pages = json.readValue(source.getPayloadPagesJson(),new TypeReference<List<String>>(){});
            var rows = parser.parseSourceView(code,day,source.getObservationCount(),pages);
            var times = new HashSet<LocalDateTime>(); rows.forEach(row->times.add(row.observedAt()));
            return times;
        } catch (WeatherObservationParser.InvalidSource | tools.jackson.core.JacksonException invalid) {
            return Set.of(); // Preserve unreadable originals but do not reuse them.
        }
    }
    private static LocalDateTime toUtc(LocalDateTime local) {
        return local.atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
    private record Candidate(Source source,boolean midnight) {}
    record Source(long jobId,long attemptId,long collectionId) {}
}
