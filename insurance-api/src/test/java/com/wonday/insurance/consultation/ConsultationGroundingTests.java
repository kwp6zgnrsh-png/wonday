package com.wonday.insurance.consultation;
import static org.assertj.core.api.Assertions.*;
import com.wonday.insurance.claim.ClaimConsultationReader.*;
import java.util.List;
import org.junit.jupiter.api.Test;
class ConsultationGroundingTests {
    final Claim claim=ConsultationServiceTests.claim(11,"REVIEWING");
    final List<ConsultationResponse.Evidence> evidence=List.of(new ConsultationResponse.Evidence("CLAIM_DECISION",11L,new Decision(claim,null,null)),
        new ConsultationResponse.Evidence("CLAIM_PAYMENT",11L,new Payment(claim,false,null,null,null,null,null)));
    @Test void generatedMoneyStatusAndDatesAreNeverForwardedAsPersonalFacts() {
        var result=ConsultationGrounding.check("내일 5만원이 입금됩니다",evidence);
        assertThat(result.outcome()).isEqualTo("FALLBACK");
        assertThat(result.answer()).contains("심사 중","확정할 수 없어요","지급 예정일").doesNotContain("5만원","내일");
    }
    @Test void validReferencesRenderServerValuesNotGeneratedValues() {
        var result=ConsultationGrounding.check("{\"factIds\":[\"e0.status\",\"e0.approval\",\"e1.date\"],\"clauseIds\":[],\"policySummary\":\"\",\"notice\":\"NONE\"}",evidence);
        assertThat(result.outcome()).isEqualTo("PASSED");assertThat(result.answer()).contains("심사 중","확정");
    }
    @Test void forgedReferencesAndAdditionalFieldsFailClosed() {
        for(String text:List.of("{\"factIds\":[\"e99.amount\"],\"clauseIds\":[],\"policySummary\":\"\",\"notice\":\"NONE\"}",
            "{\"factIds\":[],\"clauseIds\":[],\"policySummary\":\"\",\"notice\":\"NONE\",\"amount\":999}"))
            assertThat(ConsultationGrounding.check(text,evidence).outcome()).isEqualTo("FALLBACK");
    }
    @Test void citationsMustComeFromRetrievedVersionAndSummaryCannotAddPaymentPromises() {
        var policy=new PolicyRetrieval.Match(3L,"보험",1,"CLAIM",List.of(),List.of(new PolicyRetrieval.Clause("p0-7","보장","기상취소 보장",0,7)));
        var items=List.of(new ConsultationResponse.Evidence("POLICY_TERMS",11L,policy));
        String good="{\"factIds\":[],\"clauseIds\":[\"e0.p0-7\"],\"policySummary\":\"기상취소의 보장 조건을 설명하는 조항이에요.\",\"notice\":\"NONE\"}";
        assertThat(ConsultationGrounding.check(good,items).outcome()).isEqualTo("PASSED");
        assertThat(ConsultationGrounding.check(good.replace("기상취소의 보장 조건을 설명하는 조항이에요.","고객님은 내일 오만 원 입금됩니다."),items).outcome()).isEqualTo("FALLBACK");
        assertThat(ConsultationGrounding.check(good.replace("e0.p0-7","e0.p9-99"),items).outcome()).isEqualTo("FALLBACK");
    }
    @Test void policyNumbersMustExistInSelectedPassages() {
        String source="제6조 연간 한도는 200,000원입니다.";
        var policy=new PolicyRetrieval.Match(3L,"보험",1,"CURRENT_PRODUCT",List.of(),List.of(new PolicyRetrieval.Clause("p0-28","제6조",source,0,source.length())));
        var items=List.of(new ConsultationResponse.Evidence("POLICY_TERMS",null,policy));
        String good="{\"factIds\":[],\"clauseIds\":[\"e0.p0-28\"],\"policySummary\":\"약관 제6조는 연간 한도를 정하고 있어요.\",\"notice\":\"NONE\"}";
        assertThat(ConsultationGrounding.check(good,items).outcome()).isEqualTo("PASSED");
        assertThat(ConsultationGrounding.check(good.replace("제6조","제99조"),items).outcome()).isEqualTo("FALLBACK");
    }
    @Test void emptyEvidenceNeverUsesAnOldConversationAsFacts() {
        assertThat(ConsultationGrounding.check("이전 대화의 승인 금액 999999원",List.of()).answer()).doesNotContain("999999");
    }
}
