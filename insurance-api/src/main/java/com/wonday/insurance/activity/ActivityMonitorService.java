package com.wonday.insurance.activity;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Safe operator feed. The legacy private audit endpoint retains its original access boundary. */
@Service
public class ActivityMonitorService {
    private final MemberAccessService members;
    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;
    public ActivityMonitorService(MemberAccessService members,JdbcTemplate jdbc,Clock clock) {
        this.members=members;this.jdbc=new NamedParameterJdbcTemplate(jdbc);this.clock=clock;
    }
    public record Entry(String id,OffsetDateTime occurredAt,String level,String service,String action,String message,String description,String nextAction,
        String targetType,Long targetId,String state,String currentState,String actor,
        String code,String requestId,Integer httpStatus,Long durationMs,String path,String privateReason) {}
    public record Counts(long total,long info,long warn,long error) {}
    public record Bucket(int hour,long total,long warn,long error) {}
    public record Page(LocalDate date,OffsetDateTime asOf,boolean privateDetails,Counts counts,List<Bucket> buckets,
        List<Entry> items,boolean hasMore,String nextCursor) {}
    private static final Map<String,String> MESSAGES=Map.ofEntries(
        Map.entry("AUTO_RECEIVED","기상취소 보상 접수 생성"),Map.entry("HOLD","보상 심사 보류"),Map.entry("RESUME","보상 심사 재개"),
        Map.entry("APPROVE","보상 승인"),Map.entry("REJECT","보상 반려"),Map.entry("RESUBMIT","서류 보완 재접수"),
        Map.entry("WEATHER_COLLECT","기상자료 수집 시도"),Map.entry("WEATHER_RETRY","기상자료 재수집 시도"),
        Map.entry("CONTRACT_CREATED","보험 계약 생성"),Map.entry("PLATFORM_LINKED","도농 계정 연결 및 동의 저장"),
        Map.entry("ASSESSMENT","위험지수 계산 작업"),Map.entry("ASSESSMENT_DISPATCH","위험지수 요청 발행"),
        Map.entry("PLATFORM_LINK_REQUEST","도농 연동 확인 요청 실패"),Map.entry("CONTRACT_REQUEST","보험 가입 요청 실패"),
        Map.entry("CLAIM_REQUEST","보상 처리 요청 실패"),Map.entry("CANCELLATION_BATCH_REQUEST","취소 수집·접수 요청 실패"),
        Map.entry("WEATHER_BATCH_REQUEST","기상 수집 등록 요청 실패"),Map.entry("WORK_COLLECTION_FAILURE","도농 취소 기록 수집 실패"));
    // Common columns deliberately exclude customer identity, request/result JSON, endpoint query strings and raw exceptions.
    private static final String EVENTS="""
        select 0 kind,h.id source_id,h.created_at occurred_at,
          case when h.action='HOLD' then 'WARN' else 'INFO' end level,'insurance-api' service,h.action,
          'CLAIM' target_type,h.claim_case_id target_id,h.to_status state,c.status current_state,
          case when h.actor_id is null then '시스템' else '관리자' end actor,
          h.action code,null request_id,null http_status,null duration_ms,null path,h.reason private_reason
        from claim_history h join claim_case c on c.id=h.claim_case_id
        union all
        select 1,a.id,coalesce(a.finished_at,a.started_at),
          case when a.state='FAILED' then 'ERROR' else 'INFO' end,'insurance-api',concat('WEATHER_',a.trigger_type),
          'WEATHER',a.job_id,a.state,j.state,'시스템 / 관리자',a.error_code,a.request_key,null,
          case when a.finished_at is not null then timestampdiff(microsecond,a.started_at,a.finished_at) div 1000 else null end,null,null
        from weather_collection_attempt a join weather_collection_job j on j.id=a.job_id
        union all
        select 2,id,accepted_at,'INFO','insurance-api','CONTRACT_CREATED','CONTRACT',id,'CREATED',status,'가입자',null,null,null,null,null,null
        from insurance_contract
        union all
        select 3,id,consented_at,'INFO','insurance-api','PLATFORM_LINKED','LINK',id,'LINKED',
          case when revoked_at is null then 'LINKED' else 'REVOKED' end,'가입자',null,null,null,null,null,null from platform_link
        union all
        select 4,id,coalesce(result_received_at,completed_at,requested_at),
          case when status in ('FAILED','REJECTED') then 'ERROR' when status in ('PENDING','CANCELLED') then 'WARN' else 'INFO' end,
          'python-worker','ASSESSMENT','CLAIM',claim_case_id,status,status,'시스템',error_code,request_id,null,null,null,null
        from ai_analysis_job
        union all
        select 5,l.id,l.occurred_at,l.level,'insurance-api',l.action,l.target_type,l.target_id,'FAILED',null,'시스템',
          l.action,l.request_id,l.http_status,l.duration_ms,l.path_template,null from operator_failure_log l
        union all
        select 6,o.id,case when o.last_error_code is not null then coalesce(o.last_failed_at,o.created_at) else coalesce(o.published_at,o.created_at) end,
          case when o.last_error_code is not null then 'ERROR' else 'INFO' end,'insurance-api','ASSESSMENT_DISPATCH',
          'CLAIM',j.claim_case_id,o.publish_status,o.publish_status,'시스템',o.last_error_code,j.request_id,null,null,null,null
        from outbox_event o join ai_analysis_job j on j.id=o.job_id
        """;
    private static String feed() {
        StringBuilder messages=new StringBuilder("case action ");
        MESSAGES.forEach((key,value)->messages.append("when '").append(key).append("' then '").append(value).append("' "));
        messages.append("else '업무 처리 이력' end");
        return "select data.*, "+messages+" message from ("+EVENTS+") data";
    }
    private static final String FEED="select * from ("+feed()+") feed where occurred_at>=:start and occurred_at<:end and occurred_at<=:asOf";

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Page list(long admin,LocalDate date,String level,String service,String q,Integer hour,String cursor,int limit) {
        boolean privateDetails=members.canReadPrivateActivity(admin);
        if(date==null || date.getYear()<1000 || date.getYear()>9998 || !List.of("ALL","INFO","WARN","ERROR").contains(level)
            || !List.of("ALL","insurance-api","python-worker").contains(service) || q.length()>80
            || hour!=null&&(hour<0||hour>23) || limit<1||limit>100)throw invalid();
        LocalDateTime now=LocalDateTime.ofInstant(clock.instant(),ZoneOffset.UTC).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        var parameters=new HashMap<String,Object>();
        parameters.put("start",date.atStartOfDay().atOffset(ApiTime.OFFSET).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());
        parameters.put("end",date.plusDays(1).atStartOfDay().atOffset(ApiTime.OFFSET).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());
        parameters.put("asOf",now);
        String base=FEED;
        if(!service.equals("ALL")){base+=" and service=:service";parameters.put("service",service);}
        if(!q.isBlank()) {base+=" and lower(concat_ws(' ',message,action,"+(privateDetails?"code,":"")+"target_type,cast(target_id as char),state)) like :q escape '!'";
            parameters.put("q","%"+q.trim().toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%");}
        Counts counts=jdbc.queryForObject("select count(*) total,coalesce(sum(level='INFO'),0) info,coalesce(sum(level='WARN'),0) warn,coalesce(sum(level='ERROR'),0) error from ("+base+") summary",
            parameters,(rs,i)->new Counts(rs.getLong("total"),rs.getLong("info"),rs.getLong("warn"),rs.getLong("error")));
        var hours=jdbc.query("select hour(date_add(occurred_at,interval 9 hour)) hr,count(*) total,sum(level='WARN') warn,sum(level='ERROR') error from ("+base+") chart group by hr",parameters,
            (rs,i)->new Bucket(rs.getInt("hr"),rs.getLong("total"),rs.getLong("warn"),rs.getLong("error")));
        var buckets=new ArrayList<Bucket>();for(int h=0;h<24;h++){final int selected=h;buckets.add(hours.stream().filter(b->b.hour()==selected).findFirst().orElse(new Bucket(h,0,0,0)));}
        String rows=base;
        if(!level.equals("ALL")){rows+=" and level=:level";parameters.put("level",level);}
        if(hour!=null){rows+=" and hour(date_add(occurred_at,interval 9 hour))=:hour";parameters.put("hour",hour);}
        if(cursor!=null){
            var parts=decode(cursor);parameters.put("before",parts.at());parameters.put("kind",parts.kind());parameters.put("id",parts.id());
            rows+=" and (occurred_at<:before or (occurred_at=:before and (kind>:kind or (kind=:kind and source_id<:id))))";
        }
        parameters.put("limit",limit+1);
        var found=jdbc.query(rows+" order by occurred_at desc,kind asc,source_id desc limit :limit",parameters,(rs,i)->entry(rs,privateDetails));
        boolean more=found.size()>limit;var items=List.copyOf(found.subList(0,Math.min(limit,found.size())));
        return new Page(date,ApiTime.fromUtc(now),privateDetails,counts,buckets,items,more,more?encode(items.getLast()):null);
    }
    private static Entry entry(ResultSet rs,boolean details)throws SQLException {
        int kind=rs.getInt("kind");long id=rs.getLong("source_id");
        String action=rs.getString("action"),state=rs.getString("state");Integer http=rs.getObject("http_status",Integer.class);
        String description=state.equals("FAILED")||state.equals("REJECTED")&&kind==4
            ?http!=null&&http<500?"입력값 또는 처리 조건을 확인해야 하므로 요청을 완료하지 못했습니다.":"연결 또는 처리 오류로 해당 작업을 완료하지 못했습니다."
            :kind==4&&state.equals("PENDING")?"계산 결과가 보류 상태로 저장되어 있습니다. 필수 입력과 자료 품질을 확인해야 합니다."
            :kind==6&&!state.equals("PUBLISHED")?"계산 요청의 메시지 발행이 아직 완료되지 않았습니다. 저장된 발행 상태를 확인해 주세요."
            :List.of("REQUESTED","RUNNING").contains(state)?"처리 요청 또는 진행 상태가 저장되어 있습니다. 아직 완료 결과가 아닙니다."
            :action.equals("HOLD")?"추가 확인을 위한 심사 보류가 기록되었습니다.":"업무 처리 결과가 데이터베이스에 저장되어 있습니다.";
        String nextAction=kind==1?"기상자료 관리에서 해당 작업의 최근 결과와 재시도 이력을 확인해 주세요."
            :kind==4||kind==6?"보상 심사에서 계산 요청과 결과를 확인해 주세요. 계산 완료와 승인·지급 완료는 별개입니다."
            :state.equals("FAILED")?"현재 연결 상태와 처리 조건을 확인해 주세요. 재실행 전에 관련 대상의 최신 결과를 확인하세요."
            :"관련 대상의 상세 화면에서 현재 상태와 처리 이력을 확인할 수 있습니다.";
        return new Entry(kind+":"+id,ApiTime.fromUtc(rs.getObject("occurred_at",LocalDateTime.class)),rs.getString("level"),rs.getString("service"),
            action,rs.getString("message"),description,nextAction,rs.getString("target_type"),rs.getObject("target_id",Long.class),state,rs.getString("current_state"),rs.getString("actor"),
            details?rs.getString("code"):null,details?rs.getString("request_id"):null,details?rs.getObject("http_status",Integer.class):null,
            details?rs.getObject("duration_ms",Long.class):null,details?rs.getString("path"):null,details?rs.getString("private_reason"):null);
    }
    record Cursor(LocalDateTime at,int kind,long id){}
    private static String encode(Entry e){return Base64.getUrlEncoder().withoutPadding().encodeToString((e.occurredAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime()+"|"+e.id()).getBytes(StandardCharsets.UTF_8));}
    private static Cursor decode(String text){try{
        if(!text.matches("[A-Za-z0-9_-]{1,160}"))throw invalid();String[] p=new String(Base64.getUrlDecoder().decode(text),StandardCharsets.UTF_8).split("\\|",-1);if(p.length!=2)throw invalid();
        String[] ids=p[1].split(":",-1);if(ids.length!=2)throw invalid();int k=Integer.parseInt(ids[0]);long id=Long.parseLong(ids[1]);if(k<0||k>6||id<1)throw invalid();
        return new Cursor(LocalDateTime.parse(p[0]),k,id);
    }catch(RuntimeException e){throw invalid();}}
    private static ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid monitor query");}
}
