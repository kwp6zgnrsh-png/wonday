package com.wonday.insurance.activity;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.member.WeatherBatchAccountService;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Read-only feed over durable domain histories, not browser storage or reconstructed client actions. */
@Service
@Transactional(readOnly=true)
public class AdminActivityService {
    private final MemberAccessService members;
    private final NamedParameterJdbcTemplate jdbc;
    private final WeatherBatchAccountService batchActor;
    public AdminActivityService(MemberAccessService members, JdbcTemplate jdbc, WeatherBatchAccountService batchActor) {
        this.members = members; this.jdbc = new NamedParameterJdbcTemplate(jdbc); this.batchActor = batchActor;
    }
    public record Entry(String id, String scope, long sourceId, OffsetDateTime occurredAt,
        OffsetDateTime finishedAt, Long actorId, String actorName, String action, long targetId,
        Long contractId, String targetLabel, String fromStatus, String toStatus, String reason, String outcome) {}
    public record Page(List<Entry> items, boolean hasMore, String nextCursor) {}
    record Cursor(LocalDateTime at, int kind, long id) {}

    private static final String FEED = """
        select * from (
          select 0 kind, h.id source_id, h.created_at occurred_at, null finished_at,
            h.actor_id, case when h.actor_id is null then '시스템' else coalesce(m.name,'삭제된 관리자') end actor_name,
            h.action, h.claim_case_id target_id, c.contract_id,
            concat('접수 #',h.claim_case_id) target_label, h.from_status, h.to_status, h.reason,
            'SUCCESS' outcome
          from claim_history h join claim_case c on c.id=h.claim_case_id
          left join member m on m.id=h.actor_id
          union all
          select 1 kind, a.id source_id, a.started_at occurred_at, a.finished_at,
            a.requested_by_member_id actor_id, coalesce(m.name,'삭제된 관리자') actor_name,
            concat('WEATHER_',a.trigger_type) action, a.job_id target_id, null contract_id,
            concat(convert(j.station_code using utf8mb4),' · ',cast(j.observation_date as char character set utf8mb4)) target_label,
            null from_status, a.state to_status, a.error_code reason,
            case when a.state='SUCCEEDED' then 'SUCCESS' else a.state end outcome
          from weather_collection_attempt a join weather_collection_job j on j.id=a.job_id
          left join member m on m.id=a.requested_by_member_id
        ) feed where 1=1
        """;

    public Page list(long adminId, String scope, Long targetId, Long actorId, String fromDate, String toDate, String rawCursor, int limit) {
        members.requirePrivateAdmin(adminId); // Public project sessions must not link real staff to operational records.
        if (!List.of("ALL","CLAIM","WEATHER").contains(scope) || limit<1 || limit>100 ||
                targetId != null && targetId<=0 || actorId != null && actorId<=0) throw invalid();
        LocalDate from = date(fromDate), to = date(toDate);
        if (from != null && to != null && from.isAfter(to)) throw invalid();
        var parameters = new HashMap<String,Object>(); var sql = new StringBuilder(FEED);
        if (!scope.equals("ALL")) { sql.append(" and kind=:kind"); parameters.put("kind",scope.equals("CLAIM")?0:1); }
        if (targetId != null) { sql.append(" and target_id=:target"); parameters.put("target",targetId); }
        if (actorId != null) { sql.append(" and actor_id=:actor"); parameters.put("actor",actorId); }
        if (from != null) { sql.append(" and occurred_at>=:fromDate"); parameters.put("fromDate", utc(from)); }
        if (to != null) { sql.append(" and occurred_at<:toDate"); parameters.put("toDate", utc(to.plusDays(1))); }
        if (rawCursor != null) {
            Cursor cursor = decode(rawCursor);
            sql.append(" and (occurred_at<:at or (occurred_at=:at and (kind>:cursorKind or (kind=:cursorKind and source_id<:cursorId))))");
            parameters.put("at",cursor.at()); parameters.put("cursorKind",cursor.kind()); parameters.put("cursorId",cursor.id());
        }
        sql.append(" order by occurred_at desc, kind asc, source_id desc limit :count"); parameters.put("count",limit+1);
        Long systemId = batchActor.existingId();
        var rows = jdbc.query(sql.toString(), parameters, (rs,index) -> entry(rs, systemId));
        boolean more = rows.size()>limit; List<Entry> items = List.copyOf(rows.subList(0,Math.min(limit,rows.size())));
        return new Page(items,more,more?encode(items.getLast()):null);
    }
    private static Entry entry(ResultSet rs, Long systemId) throws SQLException {
        String scope=rs.getInt("kind")==0?"CLAIM":"WEATHER"; long id=rs.getLong("source_id");
        Long actorId = nullableLong(rs,"actor_id");
        boolean system = scope.equals("WEATHER") && systemId != null && systemId.equals(actorId);
        return new Entry(scope+":"+id,scope,id,ApiTime.fromUtc(rs.getObject("occurred_at",LocalDateTime.class)),
            ApiTime.fromUtc(rs.getObject("finished_at",LocalDateTime.class)), system ? null : actorId,system ? "시스템" : rs.getString("actor_name"),
            rs.getString("action"),rs.getLong("target_id"),nullableLong(rs,"contract_id"),rs.getString("target_label"),
            rs.getString("from_status"),rs.getString("to_status"),rs.getString("reason"),rs.getString("outcome"));
    }
    private static Long nullableLong(ResultSet rs,String key) throws SQLException { long value=rs.getLong(key);return rs.wasNull()?null:value; }
    private static LocalDate date(String raw) {
        if (raw==null) return null;
        try { if (!raw.matches("\\d{4}-\\d{2}-\\d{2}")) throw invalid();var value=LocalDate.parse(raw);if(value.getYear()<1000 || value.getYear()>9998)throw invalid();return value; }
        catch (java.time.DateTimeException error) { throw invalid(); }
    }
    private static LocalDateTime utc(LocalDate day) { return day.atStartOfDay().atOffset(ApiTime.OFFSET).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime(); }
    static String encode(Entry row) {
        String raw=row.occurredAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()+"|"+(row.scope().equals("CLAIM")?0:1)+"|"+row.sourceId();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
    static Cursor decode(String value) {
        try {
            if (value.length()>160 || !value.matches("[A-Za-z0-9_-]+"))throw invalid();
            String[] parts=new String(Base64.getUrlDecoder().decode(value),StandardCharsets.UTF_8).split("\\|",-1);
            if(parts.length!=3 || !parts[1].matches("[01]") || !parts[2].matches("[1-9][0-9]*"))throw invalid();
            LocalDateTime at=LocalDateTime.parse(parts[0]); long id=Long.parseLong(parts[2]);
            if(id<=0 || at.getYear()<1000 || at.getYear()>9999 || at.getNano()%1000!=0)throw invalid();
            return new Cursor(at,Integer.parseInt(parts[1]),id);
        } catch (IllegalArgumentException | java.time.DateTimeException error) { throw invalid(); }
    }
    private static ResponseStatusException invalid() { return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid activity log query"); }
}
