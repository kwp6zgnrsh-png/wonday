package com.wonday.insurance.claim;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Customer-owned, read-only projection. Do not send raw work/assessment JSON or banking identifiers to the model. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClaimConsultationReader {
    private final ClaimRepository claims;
    private final ClaimHistoryRepository history;
    private final MemberAccessService members;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public record Claim(long id, long contractId, String productName, String status,
            OffsetDateTime openedAt, OffsetDateTime updatedAt, String workDate) {}
    public record Page(List<Claim> claims, boolean hasMore, Long nextBeforeClaimId) {}
    public record Progress(Claim claim, String holdReason, String eventType, String reasonCode) {}
    public record Approval(long amount, String currency, Long assessmentId, String targetIndex,
            BigDecimal score, String ruleVersion, Long scheduledAmount, Long annualLimit, Long annualRemaining) {}
    public record Decision(Claim claim, String rejectionReason, Approval approval) {}
    public record Payment(Claim claim, boolean paymentRecordExists, Long amount, String currency,
            String paymentStatus, OffsetDateTime requestedAt, OffsetDateTime paidAt) {}

    public Page list(long memberId, Long beforeClaimId) {
        members.requireWorker(memberId);
        var rows = claims.findOwnedConsultation(memberId, beforeClaimId, PageRequest.of(0, 11));
        boolean more = rows.size() > 10;
        var visible = rows.subList(0, Math.min(10, rows.size()));
        return new Page(visible.stream().map(this::claim).toList(), more, more ? visible.getLast().getId() : null);
    }
    public Progress progress(long memberId, long claimId) {
        var row = owned(memberId, claimId);
        String hold = ClaimCase.ON_HOLD.equals(row.getStatus()) ? reason(claimId, "HOLD", ClaimCase.ON_HOLD) : null;
        return new Progress(claim(row), hold, bounded(row.getEventType(), 64), bounded(row.getReasonCode(), 64));
    }
    public Decision decision(long memberId, long claimId) {
        var row = owned(memberId, claimId);
        String rejected = ClaimCase.REJECTED.equals(row.getStatus()) ? reason(claimId, ClaimHistory.REJECT, ClaimCase.REJECTED) : null;
        var approvals = jdbc.query("select amount_krw, decision_snapshot from claim_approval where claim_case_id=?", (rs, n) -> {
            var saved = json.readTree(rs.getString("decision_snapshot"));
            long amount = rs.getLong("amount_krw");
            Long snapshotAmount = number(saved, "amount");
            if (snapshotAmount == null || snapshotAmount != amount || amount <= 0) throw new IllegalStateException("Invalid approval snapshot");
            JsonNode score = saved.get("score");
            return new Approval(amount, "KRW", number(saved, "assessmentId"), text(saved, "targetIndex", 32),
                score != null && score.isNumber() ? score.decimalValue() : null, text(saved, "ruleVersion", 100),
                number(saved, "scheduledAmount"), number(saved, "annualLimit"), number(saved, "annualRemaining"));
        }, claimId);
        return new Decision(claim(row), rejected, approvals.isEmpty() ? null : approvals.getFirst());
    }
    public Payment payment(long memberId, long claimId) {
        var row = owned(memberId, claimId);
        Claim claim = claim(row);
        var payments = jdbc.query("""
            select amount,currency,status,requested_at,paid_at from insurance_payout where claim_case_id=?
            """, (rs, n) -> new Payment(claim, true, rs.getLong("amount"), rs.getString("currency"), rs.getString("status"),
                ApiTime.fromUtc(rs.getObject("requested_at", java.time.LocalDateTime.class)),
                ApiTime.fromUtc(rs.getObject("paid_at", java.time.LocalDateTime.class))), claimId);
        return payments.isEmpty() ? new Payment(claim, false, null, null, null, null, null) : payments.getFirst();
    }
    private ClaimRepository.ClaimRow owned(long memberId, long claimId) {
        members.requireWorker(memberId);
        return claims.findOwned(memberId, claimId).stream().findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Claim does not exist"));
    }
    private Claim claim(ClaimRepository.ClaimRow row) {
        String date = text(json.readTree(row.getWorkSnapshot()), "agreedWorkDate", 10);
        if (date != null && !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) date = null;
        return new Claim(row.getId(), row.getContractId(), bounded(row.getProductName(), 160), row.getStatus(),
            ApiTime.fromUtc(row.getOpenedAt()), ApiTime.fromUtc(row.getUpdatedAt()), date);
    }
    private String reason(long claimId, String action, String status) {
        return history.findFirstByClaimCaseIdAndActionAndToStatusOrderByIdDesc(claimId, action, status)
            .map(entry -> bounded(entry.getReason(), 1000)).orElse(null);
    }
    private static String text(JsonNode node, String field, int max) {
        if (node == null || !node.isObject()) return null;
        var value = node.get(field);
        return value != null && value.isString() ? bounded(value.stringValue(), max) : null;
    }
    private static Long number(JsonNode node, String field) {
        if (node == null || !node.isObject()) return null;
        var value = node.get(field);
        if (value == null || value.isNull()) return null;
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0)
            throw new IllegalStateException("Invalid approval amount");
        return value.longValue();
    }
    private static String bounded(String value, int max) { return value == null ? null : value.substring(0, Math.min(value.length(), max)); }
}
