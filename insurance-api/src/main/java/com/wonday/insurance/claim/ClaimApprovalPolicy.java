package com.wonday.insurance.claim;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Reads persisted worker results and operator-registered payout bands; never invents a score or amount. */
@Component
@RequiredArgsConstructor
class ClaimApprovalPolicy {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    record Decision(boolean ready, String blockedReason, Long assessmentId, String targetIndex,
        BigDecimal score, Long payoutBandId, Long amount, String ruleVersion, boolean approved) {}
    private Decision blocked(String reason) {
        return new Decision(false, reason, null, null, null, null, null, null, false);
    }

    Decision preview(long id, String status) {
        var approved = jdbc.queryForList("select decision_snapshot from claim_approval where claim_case_id=?", id);
        if (!approved.isEmpty()) {
            var saved = json.readTree(approved.getFirst().get("decision_snapshot").toString());
            return new Decision(false, "ALREADY_APPROVED", saved.get("assessmentId").longValue(),
                saved.get("targetIndex").asString(), saved.get("score").decimalValue(),
                saved.get("payoutBandId").longValue(), saved.get("amount").longValue(),
                saved.get("ruleVersion").asString(), true);
        }
        if (List.of("APPROVED", "PAID").contains(status)) return blocked("APPROVAL_RECORD_MISSING");
        if (!List.of("REVIEWING", "ON_HOLD").contains(status)) return blocked("CLAIM_NOT_REVIEWING");
        return evaluate(id, false);
    }

    Decision evaluate(long id, boolean locking) {
        var context = jdbc.queryForList("""
            select c.trigger_event_id,c.work_snapshot,i.product_version_id,e.source_payload
            from claim_case c join insurance_contract i on i.id=c.contract_id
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
        var result = results.getFirst();
        JsonNode data = json.readTree(result.get("index_results_json").toString());
        JsonNode quality = json.readTree(result.get("data_quality_json").toString());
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
        return new Decision(true,null,number(result,"id"),target,score,number(band,"id"),
            number(band,"amount_krw"),band.get("rule_version").toString(),false);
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
    private static boolean hasItems(JsonNode node,String key) {
        var value=node == null ? null : node.get(key);
        return value!=null && (!value.isArray() || !value.isEmpty());
    }
}
