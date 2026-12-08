package com.wonday.insurance.consultation;

import com.wonday.insurance.claim.ClaimConsultationReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.server.ResponseStatusException;

/** One instance per request. The authenticated member ID is never a model-controlled argument. */
final class ConsultationTools {
    private final long memberId;
    private final ClaimConsultationReader reader;
    private final Map<String, ConsultationResponse.Evidence> evidence = new LinkedHashMap<>();
    private final List<ConsultationResponse.ToolUse> uses = new ArrayList<>();
    private final Map<String, Result> results = new LinkedHashMap<>();
    record Result(boolean available, String code, Object facts) {}

    ConsultationTools(long memberId, ClaimConsultationReader reader) { this.memberId = memberId; this.reader = reader; }

    @Tool(description = "로그인한 고객의 청구를 최신순으로 최대 10개 조회한다. 질문에 청구 번호가 없거나 여러 청구를 비교할 때 먼저 사용한다. 다음 페이지가 있으면 nextBeforeClaimId를 beforeClaimId에 넣는다.")
    public Result findMyClaims(@ToolParam(description = "첫 페이지는 생략. 다음 페이지 조회 시 직전 결과의 nextBeforeClaimId.", required = false) Long beforeClaimId) {
        if (beforeClaimId != null && beforeClaimId <= 0) return invalid();
        return read("findMyClaims", null, "CLAIM_LIST", "list:" + beforeClaimId, () -> reader.list(memberId, beforeClaimId));
    }

    @Tool(description = "로그인한 고객 본인 청구의 현재 심사 상태, 접수 시각, 근무일, 보류 사유를 조회한다. 지급 완료 여부는 getClaimPayment로 별도 확인한다.")
    public Result getClaimProgress(@ToolParam(description = "본인 청구 목록 또는 고객이 명시한 양의 청구 번호") long claimId) {
        if (claimId <= 0) return invalid();
        return read("getClaimProgress", claimId, "CLAIM_PROGRESS", "progress:" + claimId, () -> reader.progress(memberId, claimId));
    }

    @Tool(description = "로그인한 고객 본인 청구의 저장된 거절 사유 또는 승인 당시 확정된 금액·지수·점수·규칙·연간 한도 근거를 조회한다. 승인 기록이 없으면 금액을 추정하지 않는다.")
    public Result getClaimDecision(@ToolParam(description = "본인 청구 목록 또는 고객이 명시한 양의 청구 번호") long claimId) {
        if (claimId <= 0) return invalid();
        return read("getClaimDecision", claimId, "CLAIM_DECISION", "decision:" + claimId, () -> reader.decision(memberId, claimId));
    }

    @Tool(description = "로그인한 고객 본인 청구의 실제 지급 기록과 지급 상태·금액·지급 완료 시각을 조회한다. 승인과 입금 완료는 다르며 지급 예정일을 추정하지 않는다.")
    public Result getClaimPayment(@ToolParam(description = "본인 청구 목록 또는 고객이 명시한 양의 청구 번호") long claimId) {
        if (claimId <= 0) return invalid();
        return read("getClaimPayment", claimId, "CLAIM_PAYMENT", "payment:" + claimId, () -> reader.payment(memberId, claimId));
    }

    private Result read(String name, Long claimId, String kind, String key, Supplier<Object> read) {
        Result result = results.get(key);
        if (result == null) {
            try {
                Object facts = read.get();
                result = new Result(true, "OK", facts);
                evidence.put(key, new ConsultationResponse.Evidence(kind, claimId, facts));
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().value() != 404) throw ConsultationException.unavailable();
                // A foreign claim and a nonexistent claim intentionally have the same result.
                result = new Result(false, "CLAIM_NOT_FOUND", null);
            } catch (RuntimeException exception) {
                // Sanitize before Spring AI's tool executor can observe/log the exception.
                throw ConsultationException.unavailable();
            }
            results.put(key, result);
        }
        uses.add(new ConsultationResponse.ToolUse(name, claimId, result.code()));
        return result;
    }
    private Result invalid() { return new Result(false, "INVALID_CLAIM_ID", null); }
    List<ConsultationResponse.Evidence> evidence() { return List.copyOf(evidence.values()); }
    List<ConsultationResponse.ToolUse> uses() { return List.copyOf(uses); }
}
