package com.wonday.insurance.claim;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.wonday.insurance.assessment.WeatherAssessmentApprovalGuard;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Reads persisted worker results and operator-registered payout bands; never invents a score or amount. */
@Component
@RequiredArgsConstructor
class ClaimApprovalPolicy {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final WeatherAssessmentApprovalGuard assessmentApprovalGuard; //kwp6zgnrsh


    record Decision(boolean ready, String blockedReason, Long assessmentId, String targetIndex,
        BigDecimal score, Long payoutBandId, Long amount, String ruleVersion, boolean approved,
        Long scheduledAmount, Long annualLimit, Long annualRemaining,
        String workDate, Long representativeAssignmentId) {}
    private Decision blocked(String reason) {
        return new Decision(false, reason, null, null, null, null, null, null, false, null, null, null, null, null);
    }

    Decision preview(long id, String status) {
        var approved = jdbc.queryForList("select decision_snapshot from claim_approval where claim_case_id=?", id);
        if (!approved.isEmpty()) {
            var saved = json.readTree(approved.getFirst().get("decision_snapshot").toString());
            return new Decision(false, "ALREADY_APPROVED", saved.get("assessmentId").longValue(),
                saved.get("targetIndex").asString(), saved.get("score").decimalValue(),
                saved.get("payoutBandId").longValue(), saved.get("amount").longValue(),
                saved.get("ruleVersion").asString(), true, optionalLong(saved,"scheduledAmount"),
                optionalLong(saved,"annualLimit"),optionalLong(saved,"annualRemaining"),text(saved,"workDate"),optionalLong(saved,"representativeAssignmentId"));
        }
        if (List.of("APPROVED", "PAID").contains(status)) return blocked("APPROVAL_RECORD_MISSING");
        if (!List.of("REVIEWING", "ON_HOLD").contains(status)) return blocked("CLAIM_NOT_REVIEWING");
        return evaluate(id, false);
    }

    void lockContract(long claimId) {
        var ids=jdbc.queryForList("select contract_id from claim_case where id=?",Long.class,claimId);
        if (ids.isEmpty()) throw AdminClaimQueryException.notFound();
        jdbc.queryForObject("select id from insurance_contract where id=? for update",Long.class,ids.getFirst());
    }

    Decision evaluate(long id, boolean locking) {
        var context = jdbc.queryForList("""
            select c.trigger_event_id,c.work_snapshot,c.contract_id,c.platform_assignment_id,i.product_version_id,e.source_payload,v.payout_rules_json
            from claim_case c join insurance_contract i on i.id=c.contract_id
            join product_version v on v.id=i.product_version_id
            join platform_work_event e on e.id=c.trigger_event_id where c.id=?
            """, id);
        if (context.isEmpty()) return blocked("CLAIM_DATA_UNAVAILABLE");
        var c = context.getFirst();
        if (c.get("source_payload") == null) return blocked("CLAIM_DATA_UNAVAILABLE");
        var work = json.readTree(c.get("work_snapshot").toString());
        var event = json.readTree(c.get("source_payload").toString());
        String reason = text(event, "weatherReasonCode");
        String target = "HEAT".equals(reason) ? "R2" : List.of("RAIN","WIND").contains(reason == null ? "" : reason) ? "R1" : null;
        String group = text(work, "agreedWorkGroupId");
        if (target == null || group == null) return blocked("CLAIM_DATA_UNAVAILABLE");
        try { com.wonday.insurance.work.WorkGroupId.valueOf(group); }
        catch (IllegalArgumentException invalid) { return blocked("CLAIM_DATA_UNAVAILABLE"); }
        var results = jdbc.queryForList("""
            select id,work_event_id,index_results_json,data_quality_json from risk_assessment
            where claim_case_id=? order by revision_no desc limit 1
            """ + (locking ? " for update" : ""), id);
        if (results.isEmpty()) return blocked("MODEL_RESULT_MISSING");
        Map<String, Object> result = results.getFirst();
        JsonNode data = json.readTree(result.get("index_results_json").toString());
        JsonNode quality = json.readTree(result.get("data_quality_json").toString());
        // 이전 평가가 존재하더라도 최신 계산 작업이 완료되지 않았다면
        // 해당 평가를 승인 후보로 사용하지 않는다.
        String blockingReason = assessmentApprovalGuard.blockingReason(id, number(result, "id"), text(data, "request_id"), target);
        if (blockingReason != null) {return blocked(blockingReason);}
        if ((data.has("claim_case_id") && (!data.get("claim_case_id").isIntegralNumber() || data.get("claim_case_id").longValue()!=id))
            || number(result,"work_event_id") != number(c,"trigger_event_id")
            || !"CALCULATED".equals(text(data,"status")) || !target.equals(text(data,"target_index"))
            || data.get("score") == null || !data.get("score").isNumber())
            return blocked("MODEL_RESULT_NOT_READY");
        BigDecimal score = data.get("score").decimalValue();
        if (score.compareTo(BigDecimal.ZERO)<0 || score.compareTo(new BigDecimal("100"))>0)
            return blocked("MODEL_RESULT_NOT_READY");
        var claimCalculation = data.get("claim_calculation");
        if (claimCalculation != null && !"PAYABLE".equals(text(claimCalculation,"status")))
            return blocked("MODEL_RESULT_NOT_PAYABLE");
        if (hasItems(quality,"missing_features") || hasItems(quality,"pending_reasons")
            || hasItems(data.get("data_quality"),"missing_features") || hasItems(claimCalculation,"pending_reasons"))
            return blocked("MODEL_QUALITY_PENDING");
        var bands = jdbc.queryForList("""
            select id,amount_krw,rule_version from claim_payout_band
            where product_version_id=? and work_group_id=? and target_index=? and enabled=true
              and score_from<=? and (score_to>? or (score_to=100 and ?=100))
            order by id
            """ + (locking ? " for share" : ""), number(c,"product_version_id"),group,target,score,score,score);
        if (bands.isEmpty()) return blocked("PAYOUT_TABLE_MISSING");
        if (bands.size()!=1) return blocked("PAYOUT_TABLE_AMBIGUOUS");
        var band=bands.getFirst();
        if (number(band,"amount_krw")<=0) return blocked("NO_PAYABLE_AMOUNT");
        long scheduled=number(band,"amount_krw"),amount=scheduled;
        Long annualLimit=null,remaining=null;
        var rules=json.readTree(c.get("payout_rules_json").toString());
        String workDate=null;
        Long representativeAssignment=null;
        if (rules.has("dailyClaimLimit")) {
            if (!rules.get("dailyClaimLimit").isIntegralNumber() || rules.get("dailyClaimLimit").decimalValue().compareTo(BigDecimal.ONE)!=0)
                return blocked("DAILY_LIMIT_UNAVAILABLE");
            workDate=confirmedKoreanWorkDate(work,number(c,"platform_assignment_id"));
            if (workDate==null) return blocked("DAILY_WORK_UNCONFIRMED");
            var reservations=jdbc.queryForList("""
                select c.work_snapshot,c.platform_assignment_id from claim_case c
                left join claim_approval a on a.claim_case_id=c.id
                left join insurance_payout p on p.claim_case_id=c.id
                where c.contract_id=? and c.id<>? and (a.claim_case_id is not null or p.id is not null or c.status in ('APPROVED','PAID'))
                """,number(c,"contract_id"),id);
            for (var reservation:reservations) {
                String reservedDate=confirmedKoreanWorkDate(json.readTree(reservation.get("work_snapshot").toString()),number(reservation,"platform_assignment_id"));
                if (reservedDate==null) return blocked("DAILY_WORK_UNCONFIRMED");
                if (workDate.equals(reservedDate)) return blocked("DAILY_ALREADY_APPROVED");
            }
            representativeAssignment=number(c,"platform_assignment_id");
        }
        var limit=rules.get("annualAmountLimit");
        if (limit!=null && !limit.isNull()) {
            if (!limit.isIntegralNumber() || limit.decimalValue().signum()<=0
                || limit.decimalValue().compareTo(BigDecimal.valueOf(Long.MAX_VALUE))>0) return blocked("ANNUAL_LIMIT_UNAVAILABLE");
            annualLimit=limit.longValue();
            var usage=jdbc.queryForMap("""
                select coalesce(sum(case when a.claim_case_id is not null then a.amount_krw
                    when c.status in ('APPROVED','PAID') then coalesce(p.amount,0) else 0 end),0) used,
                  coalesce(sum(case when c.status in ('APPROVED','PAID') and a.claim_case_id is null and p.id is null then 1 else 0 end),0) missing
                from claim_case c left join claim_approval a on a.claim_case_id=c.id
                left join insurance_payout p on p.claim_case_id=c.id where c.contract_id=? and c.id<>?
                """,number(c,"contract_id"),id);
            if (number(usage,"missing")>0) return blocked("CONTRACT_APPROVAL_AMOUNT_UNKNOWN");
            var used=new BigDecimal(usage.get("used").toString());
            if (used.signum()<0) return blocked("ANNUAL_LIMIT_UNAVAILABLE");
            if (used.compareTo(BigDecimal.valueOf(annualLimit))>=0) return blocked("ANNUAL_LIMIT_EXHAUSTED");
            remaining=annualLimit-used.longValueExact();
            amount=Math.min(scheduled,remaining);
        }
        return new Decision(true,null,number(result,"id"),target,score,number(band,"id"),
            amount,band.get("rule_version").toString(),false,scheduled,annualLimit,remaining,workDate,representativeAssignment);
    }

    private static String confirmedKoreanWorkDate(JsonNode work,long assignmentId) {
        try {
            if (!work.has("assignmentId") || !work.get("assignmentId").isIntegralNumber()
                || work.get("assignmentId").longValue()!=assignmentId) return null;
            LocalDate date=LocalDate.parse(text(work,"agreedWorkDate"));
            OffsetDateTime start=OffsetDateTime.parse(text(work,"agreedStartAt"));
            OffsetDateTime confirmed=OffsetDateTime.parse(text(work,"confirmedAt"));
            if (!ZoneId.of(text(work,"agreedTimeZone")).getRules().getOffset(start.toInstant()).equals(ZoneOffset.ofHours(9))
                || !start.atZoneSameInstant(ZoneId.of("Asia/Seoul")).toLocalDate().equals(date)
                || confirmed.isAfter(start)) return null;
            return date.toString();
        } catch (java.time.DateTimeException | NullPointerException invalid) { return null; }
    }

    void save(long claimId,long adminId,Decision decision,String reason,java.time.LocalDateTime at) {
        jdbc.update("""
            insert into claim_approval(claim_case_id,assessment_id,payout_band_id,approved_by,amount_krw,decision_snapshot,reason,approved_at)
            values (?,?,?,?,?,?,?,?)
            """,claimId,decision.assessmentId(),decision.payoutBandId(),adminId,decision.amount(),
            json.writeValueAsString(decision),reason.strip(),at);
    }
    private static long number(Map<String,Object> row,String key) {
        return ((Number)row.get(key)).longValue();
    }
    private static String text(JsonNode node,String key) {
        var value=node == null ? null : node.get(key);
        return value!=null && value.isString() ? value.asString() : null;
    }
    private static Long optionalLong(JsonNode node,String key) {
        var value=node.get(key);return value==null || value.isNull()?null:value.longValue();
    }
    private static boolean hasItems(JsonNode node,String key) {
        var value=node == null ? null : node.get(key);
        return value!=null && (!value.isArray() || !value.isEmpty());
    }
}
