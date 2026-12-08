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
    private final com.wonday.insurance.product.PolicyConsultationReader policies;
    private final PolicyRetrieval retrieval;
    private final ConsultationTelemetry.Run telemetry;
    private final Map<String, ConsultationResponse.Evidence> evidence = new LinkedHashMap<>();
    private final List<ConsultationResponse.ToolUse> uses = new ArrayList<>();
    private final Map<String, Result> results = new LinkedHashMap<>();
    record Result(boolean available, String code, Object facts, String evidenceId, List<ConsultationGrounding.Fact> answerFacts) {}

    ConsultationTools(long memberId, ClaimConsultationReader reader) { this(memberId, reader, null, new PolicyRetrieval(), ConsultationTelemetry.noop()); }
    ConsultationTools(long memberId, ClaimConsultationReader reader, com.wonday.insurance.product.PolicyConsultationReader policies, PolicyRetrieval retrieval, ConsultationTelemetry.Run telemetry) {
        this.memberId=memberId; this.reader=reader; this.policies=policies; this.retrieval=retrieval; this.telemetry=telemetry;
    }
    @Tool(description = "보험 설명이나 약관 근거 질문에서 관련 조항을 검색한다. 개인 청구에 대한 질문은 claimId를 반드시 지정한다. 서버가 가입 당시 상품 버전으로 제한한다. 일반 상품 설명은 claimId를 생략하고 productId를 지정하거나 상품 선택 목록을 받는다. 검색 결과만으로 실제 지급을 판정하지 않는다.")
    public Result searchPolicyTerms(@ToolParam(description="관련 조항 검색어. 사용자 질문의 핵심 내용을 유지한다.") String query,
        @ToolParam(description="개인 청구의 약관 질문이면 본인 청구 번호. 일반 상품 설명이면 생략.", required=false) Long claimId,
        @ToolParam(description="일반 상품 설명의 상품 번호. 모르면 생략해 상품 선택 목록 확인.", required=false) Long productId) {
        if(query==null || query.isBlank() || query.length()>300 || claimId!=null && claimId<=0 || productId!=null && productId<=0) return invalid();
        return read("searchPolicyTerms",claimId,"POLICY_TERMS","terms:"+claimId+":"+productId+":"+query,()-> {
            if(policies==null) throw ConsultationException.unavailable();
            var doc=policies.resolve(memberId,claimId,productId);
            if(doc==null) return new PolicyRetrieval.Match(null,null,null,"SELECT_PRODUCT",policies.catalog(memberId),List.of());
            String search=query;
            if(claimId!=null) {
                var decision=reader.decision(memberId,claimId);
                if(decision.rejectionReason()!=null) search+=" "+decision.rejectionReason()+" 근무 작업 보험금 지급사유";
            }
            return retrieval.search(doc,search,claimId!=null);
        });
    }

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
        long started=System.nanoTime();
        Result result = results.get(key);
        try {
        if (result == null) {
            try {
                Object facts = read.get();
                var item=new ConsultationResponse.Evidence(kind,claimId,facts);
                String id="e"+evidence.size();
                result = new Result(true, "OK", facts,id,ConsultationGrounding.facts(id,item));
                evidence.put(key,item);
            } catch (ResponseStatusException exception) {
                if (exception.getStatusCode().value() != 404) throw ConsultationException.unavailable();
                // A foreign claim and a nonexistent claim intentionally have the same result.
                result = new Result(false, "CLAIM_NOT_FOUND", null,null,List.of());
            } catch (RuntimeException exception) {
                // Sanitize before Spring AI's tool executor can observe/log the exception.
                throw ConsultationException.unavailable();
            }
            results.put(key, result);
        }
        uses.add(new ConsultationResponse.ToolUse(name, claimId, result.code()));
        return result;
        } finally { telemetry.tool(name, result==null?"ERROR":result.code(),System.nanoTime()-started); }
    }
    private Result invalid() { return new Result(false, "INVALID_ARGUMENT", null,null,List.of()); }
    List<ConsultationResponse.Evidence> evidence() { return List.copyOf(evidence.values()); }
    List<ConsultationResponse.ToolUse> uses() { return List.copyOf(uses); }
}
