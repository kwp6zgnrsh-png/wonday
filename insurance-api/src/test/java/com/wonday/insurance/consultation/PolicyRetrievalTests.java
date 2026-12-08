package com.wonday.insurance.consultation;
import static org.assertj.core.api.Assertions.*;
import com.wonday.insurance.product.PolicyConsultationReader.Document;
import org.junit.jupiter.api.Test;
class PolicyRetrievalTests {
    @Test void searchesArticleBoundariesAndPreservesExactOriginalOffsets() {
        String text="약관 안내\n제1조(보장)\n기상취소를 보장합니다.\n제2조(면책)\n단순 변심은 보상하지 않습니다.";
        var result=new PolicyRetrieval().search(new Document(3,"기상보험",1,text),"단순 변심 면책",true);
        assertThat(result.scope()).isEqualTo("CLAIM");
        assertThat(result.clauses().getFirst().title()).contains("제2조");
        result.clauses().forEach(c->assertThat(text.substring(c.startOffset(),c.endOffset())).isEqualTo(c.text()));
    }
    @Test void doesNotFillAnIrrelevantQueryWithFirstPassages() {
        var result=new PolicyRetrieval().search(new Document(3,"기상보험",1,"제1조(보장)\n강수량과 풍속 기준"),"자동차 도난",false);
        assertThat(result.clauses()).isEmpty();
    }
    @Test void longArticlesAreBoundedAndIdsStable() {
        String text="제1조(보장)\n"+"기상취소 ".repeat(2000);
        var first=new PolicyRetrieval().search(new Document(3,"보험",1,text),"기상취소",false);
        assertThat(first.clauses()).hasSize(4).allSatisfy(c->assertThat(c.text().length()).isLessThanOrEqualTo(1200));
        assertThat(new PolicyRetrieval().search(new Document(3,"보험",1,text),"기상취소",false)).isEqualTo(first);
    }
    @Test void projectPolicyAbbreviationsAndClaimReasonRetrieveRelevantArticles() throws Exception {
        String text=new tools.jackson.databind.ObjectMapper().readTree(java.nio.file.Files.readString(java.nio.file.Path.of("docs/annual-customer-terms.json"))).get("termsText").stringValue();
        var retrieval=new PolicyRetrieval();var doc=new Document(3,"기상보험",1,text);
        assertThat(retrieval.search(doc,"온열지수 보장 조건",false).clauses()).anyMatch(c->c.title().startsWith("제5조("));
        assertThat(retrieval.search(doc,"거절 사유 취소 시점이 약관상 접수 조건에 해당하지 않음 근무 작업 보험금 지급사유",true).clauses()).anyMatch(c->c.title().startsWith("제4조("));
    }
}
