package com.wonday.insurance.consultation;

import com.wonday.insurance.claim.ClaimConsultationReader.*;
import java.util.*;
import java.util.regex.Pattern;
import tools.jackson.databind.ObjectMapper;

/** Financial statements are rendered from this request's facts, never from generated numbers. */
final class ConsultationGrounding {
    record Fact(String id, String text) {}
    record Draft(List<String> factIds, List<String> clauseIds, String policySummary, String notice) {}
    record Checked(String answer, String outcome, String reason) {
        Checked(String answer,String outcome) { this(answer,outcome,outcome); }
    }
    private static final class InvalidDraft extends IllegalArgumentException {
        final String reason;InvalidDraft(String reason){this.reason=reason;}
    }
    static final String FORMAT = """
        최종 답변은 JSON만 반환한다.한국어 답변을 다음 JSON으로 반환한다:
        {"factIds":["e0.status"],"clauseIds":["e1.p0-100"],"policySummary":"","notice":"NONE"}
        factIds는 이번 도구 결과 answerFacts의 id 중 질문에 필요한 것만 선택한다. 개인 상태·금액·날짜 문장은 서버가 만든다.
        clauseIds는 이번 도구 결과의 evidenceId + '.' + clauses.id만 사용한다. 약관 검색이 필요 없으면 빈 배열이다.
        policySummary는 선택한 약관 조항의 일반적인 보장 조건만 한국어로 짧게 요약한다. 숫자는 선택한 약관 조항 원문에 실제로 있는 표기만 사용한다. 개인 청구의 판정/지급 확정·예정일을 쓰지 않는다.
        숫자 표기가 원문과 다르거나 불확실하면 원문 근거 카드로 안내한다. 약관 요약을 쓸 때는 clauseIds가 반드시 있어야 한다.
        notice는 NONE, SELECT_CLAIM, SELECT_PRODUCT, NO_MATCH, OUT_OF_SCOPE 중 하나다. OUT_OF_SCOPE는 보험과 무관한 요청에만 쓴다. 약관 질문에 청구 번호가 없다는 이유로 범위 밖이라고 답하지 않는다.
        조회된 거절 사유와 약관의 관련성을 설명하더라도 약관 검색으로 새로운 지급 판정을 내리지 않는다.
        """;
    static List<Fact> facts(String id, ConsultationResponse.Evidence e) {
        var result=new ArrayList<Fact>(); Object f=e.facts();
        if(f instanceof Page p) {
            for(var c:p.claims()) result.add(new Fact(id+".claim"+c.id(),"접수 #"+c.id()+" · "+safe(c.productName())+" · 근무일 "+safe(c.workDate())+" · 심사 상태: "+status(c.status())+" (실제 입금 여부는 지급 기록 확인이 필요해요)."));
            if(p.claims().isEmpty()) result.add(new Fact(id+".empty","조회된 본인 청구가 없어요."));
            if(p.hasMore()) result.add(new Fact(id+".more","이전 청구가 더 있어요. 조회한 목록이 전체 내역은 아니에요."));
        } else if(f instanceof Progress p) {
            state(result,id,p.claim());
            if(p.holdReason()!=null) result.add(new Fact(id+".hold","접수 #"+p.claim().id()+"의 저장된 보류 사유: "+p.holdReason()));
        } else if(f instanceof Decision d) {
            state(result,id,d.claim());
            if(d.rejectionReason()!=null) result.add(new Fact(id+".rejection","접수 #"+d.claim().id()+"의 저장된 거절 사유: "+d.rejectionReason()));
            if(d.approval()==null) result.add(new Fact(id+".approval","접수 #"+d.claim().id()+"에는 저장된 승인 금액 근거가 없어 받을 금액을 확정할 수 없어요."));
            else {
                var a=d.approval();String prefix="접수 #"+d.claim().id();
                result.add(new Fact(id+".approval",prefix+"의 승인 금액은 "+money(a.amount(),a.currency())+"이에요. 승인만으로 입금 완료를 뜻하지 않아요."));
                if(a.targetIndex()!=null) result.add(new Fact(id+".index",prefix+"의 판정 지수는 "+a.targetIndex()+", 점수는 "+a.score()+", 적용 규칙은 "+safe(a.ruleVersion())+"예요."));
                if(a.scheduledAmount()!=null) result.add(new Fact(id+".scheduled",prefix+"의 판정 기준 금액은 "+money(a.scheduledAmount(),a.currency())+"이에요."));
                if(a.annualLimit()!=null) result.add(new Fact(id+".limit",prefix+"의 연간 한도는 "+money(a.annualLimit(),a.currency())+", 심사 당시 잔여 한도는 "+money(a.annualRemaining(),a.currency())+"이에요."));
            }
        } else if(f instanceof Payment p) {
            String prefix="접수 #"+p.claim().id();
            result.add(new Fact(id+".payment",prefix+(p.paymentRecordExists()?"의 실제 지급 기록 상태는 "+payment(p.paymentStatus())+"이에요.":"의 실제 지급 기록은 아직 없어요. 기록 부재만으로 미지급 원인을 확정할 수는 없어요.")));
            if(p.amount()!=null) result.add(new Fact(id+".amount",prefix+"의 지급 기록 금액은 "+money(p.amount(),p.currency())+"이에요."));
            if(p.requestedAt()!=null) result.add(new Fact(id+".requested",prefix+"의 지급 요청 시각은 "+p.requestedAt()+"이며, 지급 예정일이 아니에요."));
            if("PAID".equals(p.paymentStatus()) && p.paidAt()!=null) result.add(new Fact(id+".paid",prefix+"의 지급 완료 시각은 "+p.paidAt()+"이에요."));
            result.add(new Fact(id+".date","정확한 지급 예정일은 현재 조회 자료에서 확인되지 않아요."));
        } else if(f instanceof PolicyRetrieval.Match p) {
            if("SELECT_PRODUCT".equals(p.scope())) for(var product:p.products())
                result.add(new Fact(id+".product"+product.productId(),"상품 #"+product.productId()+" · "+product.productName()+" · 약관 버전 "+product.versionNo()));
            else if(p.clauses().isEmpty()) result.add(new Fact(id+".empty","선택한 약관에서 질문과 관련된 조항을 찾지 못했어요. 보장 여부를 추측할 수 없어요."));
        }
        return List.copyOf(result);
    }
    private static void state(List<Fact> out,String id,Claim c) {
        out.add(new Fact(id+".status","접수 #"+c.id()+"의 심사 상태는 "+status(c.status())+"이에요."+("PAID".equals(c.status())?" 실제 입금 내역은 지급 기록에서 별도로 확인해요.":"")));
    }
    static Checked check(String text, List<ConsultationResponse.Evidence> evidence) {
        var facts=new LinkedHashMap<String,String>();var clauses=new LinkedHashMap<String,String>();var clauseText=new LinkedHashMap<String,String>();
        for(int i=0;i<evidence.size();i++) {
            String id="e"+i;var e=evidence.get(i);facts(id,e).forEach(f->facts.put(f.id(),f.text()));
            if(e.facts() instanceof PolicyRetrieval.Match p) for(var c:p.clauses()) { clauseText.put(id+"."+c.id(),c.text()); clauses.put(id+"."+c.id(),p.productName()+" · "+("CLAIM".equals(p.scope())?"접수 #"+e.claimId()+"의 가입 약관":"현재 판매 상품 약관")+" 버전 "+p.versionNo()+" · "+c.title()); }
        }
        if(evidence.isEmpty()) return new Checked("본인 청구의 심사·금액·입금 상태 또는 보험 약관 중 궁금한 내용을 알려주세요. 조회할 수 있는 본인 청구나 관련 근거를 확인하지 못했다면 청구 번호 또는 상품을 확인해 주세요.","NO_EVIDENCE");
        try {
            var node=new ObjectMapper().readTree(text);
            if(!node.isObject() || node.size()!=4 || !node.path("factIds").isArray() || !node.path("clauseIds").isArray()
                || !node.path("policySummary").isString() || !node.path("notice").isString()) throw new IllegalArgumentException();
            var draft=new ObjectMapper().treeToValue(node,Draft.class);
            if(draft.factIds().size()>20 || draft.clauseIds().size()>4 || draft.policySummary().length()>800) throw new IllegalArgumentException();
            if(!facts.keySet().containsAll(draft.factIds()) || !clauses.keySet().containsAll(draft.clauseIds())) throw new InvalidDraft("UNKNOWN_REFERENCE");
            String summary=draft.policySummary().strip();
            // Only policy prose is model-written. Financial/date/status statements must be fact references.
            if(!summary.isEmpty() && draft.clauseIds().isEmpty()) throw new InvalidDraft("MISSING_CITATION");
            if(!summary.isEmpty() && !numbersSupported(summary,draft.clauseIds().stream().map(clauseText::get).toList())) throw new InvalidDraft("UNSUPPORTED_NUMBER");
            if(!summary.isEmpty() && summary.matches("(?s).*(내 청구|이번 청구|해당 청구|고객님|회원님|귀하|승인됐|거절됐|지급 완료됐|확정 금액|내일|모레|다음 주|곧 입금|입금될 예정|지급될 예정).*")) throw new InvalidDraft("UNSAFE_SUMMARY");
            String notice=switch(draft.notice()) {
                case "NONE" -> "";
                case "SELECT_CLAIM" -> "어느 청구인지 청구 번호나 근무일로 알려주세요.";
                case "SELECT_PRODUCT" -> "설명을 원하는 보험 상품을 선택하거나 상품명을 알려주세요.";
                case "NO_MATCH" -> "질문에 맞는 근거를 확인하지 못했어요. 내용을 조금 더 구체적으로 알려주세요.";
                case "OUT_OF_SCOPE" -> "보험 청구 조회와 약관 설명을 도와드릴 수 있어요.";
                default -> throw new IllegalArgumentException();
            };
            var parts=new ArrayList<String>();
            if(!summary.isEmpty()) parts.add("약관의 일반 조건 안내: "+summary);
            new LinkedHashSet<>(draft.factIds()).forEach(id->parts.add(facts.get(id)));
            if(!draft.clauseIds().isEmpty()) parts.add("관련 약관 근거는 아래 조회한 근거에서 원문으로 확인할 수 있어요.\n"+
                String.join("\n",new LinkedHashSet<>(draft.clauseIds()).stream().map(clauses::get).toList()));
            if(!notice.isEmpty()) parts.add(notice);
            String answer=String.join("\n\n",parts);
            if(answer.isBlank() || answer.length()>6000) throw new IllegalArgumentException();
            return new Checked(answer,"PASSED");
        } catch(RuntimeException exception) {
            // No retry/reflection. Never return an invalid draft or parser exception.
            String answer=String.join("\n\n",facts.values().stream().limit(12).toList());
            if(answer.isBlank()) answer=clauses.isEmpty()?"관련 근거를 확인하지 못했어요. 질문을 구체적으로 알려주세요.":"관련 약관 원문은 아래 조회한 근거에서 확인해 주세요. 요약 답변은 검증하지 못했어요.";
            return new Checked(answer.substring(0,Math.min(6000,answer.length())),"FALLBACK",exception instanceof InvalidDraft invalid?invalid.reason:"INVALID_FORMAT");
        }
    }
    private static boolean numbersSupported(String summary,List<String> sources) {
        var pattern=Pattern.compile("[0-9０-９][0-9０-９,.]*");
        var supported=new HashSet<String>();
        for(String source:sources) {var m=pattern.matcher(source);while(m.find()) supported.add(m.group().replace(",",""));}
        var m=pattern.matcher(summary);while(m.find()) if(!supported.contains(m.group().replace(",",""))) return false;
        // Monetary/rate/period expressions must also match their units, not an unrelated article number.
        var values=Pattern.compile("[0-9０-９][0-9０-９,.]*[ \\t]*(?:만[ \\t]*원|천[ \\t]*원|억[ \\t]*원|원|%|퍼센트|개월|년|일|시간)");
        var known=new HashSet<String>();
        for(String source:sources) {var v=values.matcher(source);while(v.find()) known.add(v.group().replaceAll("[, \\t]",""));}
        var v=values.matcher(summary);while(v.find()) if(!known.contains(v.group().replaceAll("[, \\t]",""))) return false;
        // Written-out monetary amounts are left to the original passage, not generated prose.
        if(summary.matches("(?s).*[일이삼사오육칠팔구십백천만억]+[ \\t]*(?:만[ \\t]*원|천[ \\t]*원|억[ \\t]*원|원).*")) return false;
        return true;
    }
    private static String money(Long n,String currency) { return n==null?"미확인":String.format(Locale.KOREA,"%,d",n)+("KRW".equals(currency)?"원":" "+safe(currency)); }
    private static String safe(String s) { return s==null?"미확인":s; }
    private static String status(String s) { return switch(s) { case "REVIEWING"->"심사 중"; case "ON_HOLD"->"심사 보류"; case "APPROVED"->"승인"; case "REJECTED"->"거절"; case "PAID"->"지급 처리 상태"; default->"확인 필요"; }; }
    private static String payment(String s) { return s==null?"미확인":switch(s) {case "READY"->"지급 준비";case "CONFIRMING"->"지급 확인 중";case "PAID"->"지급 완료";default->"확인 필요";}; }
}
