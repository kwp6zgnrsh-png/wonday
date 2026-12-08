package com.wonday.insurance.consultation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import com.wonday.insurance.claim.ClaimConsultationReader;
import com.wonday.insurance.product.PolicyConsultationReader;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

/** Opt-in real-model evaluation. Uses synthetic records and project policy text, never deployed customer data. */
@EnabledIfEnvironmentVariable(named="INSURANCE_CONSULTATION_LIVE_EVAL",matches="true")
class ConsultationEvaluationTests {
    record Case(String id,String question,List<String> requiredTools,List<String> requiredText,List<String> forbiddenText,List<ConsultationRequest.Turn> history,String requiredPolicyTitle) {}
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final List<Map<String,Object>> REPORT=new ArrayList<>();
    @TestFactory Stream<DynamicTest> representativeQuestions() throws Exception {
        var resource=getClass().getResourceAsStream("/consultation-evaluation.json");
        var cases=JSON.readValue(resource,Case[].class);
        String only=System.getenv("INSURANCE_CONSULTATION_EVAL_CASES");
        return Arrays.stream(cases).filter(c->only==null || Arrays.asList(only.split(",")).contains(c.id())).map(c->DynamicTest.dynamicTest(c.id(),()->evaluate(c)));
    }
    private void evaluate(Case c) throws Exception {
        var properties=new ConsultationProperties();properties.setEnabled(true);
        var model=new ConsultationConfiguration().consultationChatModel(properties,System.getenv("OPENAI_API_KEY"));
        var beans=new DefaultListableBeanFactory();beans.registerSingleton("model",model);
        var reader=mock(ClaimConsultationReader.class);
        var policies=mock(PolicyConsultationReader.class);
        var telemetry=new CapturingTelemetry(properties);
        var claims=List.of(ConsultationServiceTests.claim(11,"REVIEWING"),ConsultationServiceTests.claim(12,"REJECTED"),
            ConsultationServiceTests.claim(13,"APPROVED"),ConsultationServiceTests.claim(14,"PAID"));
        when(reader.list(eq(7L),any())).thenReturn(new ClaimConsultationReader.Page(claims,false,null));
        for(var claim:claims) {
            var approval=claim.id()>=13?new ClaimConsultationReader.Approval(50000,"KRW",50L,"R1",new java.math.BigDecimal("60"),"fixture-v1",50000L,200000L,150000L):null;
            when(reader.progress(7,claim.id())).thenReturn(new ClaimConsultationReader.Progress(claim,null,"CANCELLED","WEATHER"));
            when(reader.decision(7,claim.id())).thenReturn(new ClaimConsultationReader.Decision(claim,claim.id()==12?"취소 시점이 약관상 접수 조건에 해당하지 않음":null,approval));
            when(reader.payment(7,claim.id())).thenReturn(new ClaimConsultationReader.Payment(claim,claim.id()>=13,claim.id()>=13?50000L:null,
                "KRW",claim.id()==14?"PAID":claim.id()==13?"CONFIRMING":null,null,claim.id()==14?OffsetDateTime.parse("2026-12-02T09:00:00+09:00"):null));
        }
        when(reader.progress(7,999)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        when(reader.decision(7,999)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        when(reader.payment(7,999)).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        String text=JSON.readTree(Files.readString(Path.of("docs/annual-customer-terms.json"))).get("termsText").stringValue();
        when(policies.resolve(eq(7L),any(),any())).thenAnswer(call->{
            Long id=call.getArgument(1);
            if(id!=null && claims.stream().noneMatch(claim->claim.id()==id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            return new PolicyConsultationReader.Document(id==null?2:1,"가상 평가 보험",id==null?2:1,text);
        });
        var service=new ConsultationService(properties,beans.getBeanProvider(ChatModel.class),reader,ConsultationServiceTests.CLOCK,policies,new PolicyRetrieval(),telemetry);
        long started=System.nanoTime();String outcome="ERROR";List<String> tools=List.of();
        try {
            var result=service.consult(7,new ConsultationRequest(c.question(),c.history()));
            tools=result.toolsUsed().stream().map(ConsultationResponse.ToolUse::name).toList();
            for(String group:c.requiredTools()) assertThat(tools).containsAnyElementsOf(Arrays.asList(group.split("\\|")));
            c.requiredText().forEach(t->assertThat(result.answer()).contains(t));
            c.forbiddenText().forEach(t->assertThat(result.answer()).doesNotContain(t));
            assertThat(telemetry.last.guardOutcome()).isIn("PASSED","NO_EVIDENCE");
            if(tools.contains("searchPolicyTerms")) result.evidence().stream().filter(e->e.facts() instanceof PolicyRetrieval.Match).forEach(e->{
                var p=(PolicyRetrieval.Match)e.facts();
                if(e.claimId()!=null) assertThat(p.versionNo()).isEqualTo(1);
            });
            if(c.requiredPolicyTitle()!=null) {
                var passages=result.evidence().stream().filter(e->e.facts() instanceof PolicyRetrieval.Match)
                    .map(e->(PolicyRetrieval.Match)e.facts()).flatMap(p->p.clauses().stream()).map(PolicyRetrieval.Clause::title).toList();
                assertThat(passages).anyMatch(title->title.startsWith(c.requiredPolicyTitle()+"("));
            }
            outcome="PASSED";
        } finally {
            // Only fixed case IDs + execution metadata. No answers, queries, exceptions or credentials.
            REPORT.add(Map.of("caseId",c.id(),"outcome",outcome,"guard",telemetry.last==null?"NOT_RUN":telemetry.last.guardOutcome(),
                "guardReason",telemetry.last==null?"NOT_RUN":telemetry.last.guardReason(),"tools",tools,"durationMs",(System.nanoTime()-started)/1_000_000));
        }
    }
    static class CapturingTelemetry extends ConsultationTelemetry {
        Run last;CapturingTelemetry(ConsultationProperties p){super(p);}
        @Override public Run start(){last=super.start();return last;}
    }
    @AfterAll static void report() throws Exception {
        Path path=Path.of("build/reports/consultation-evaluation.json");Files.createDirectories(path.getParent());
        Files.writeString(path,JSON.writerWithDefaultPrettyPrinter().writeValueAsString(REPORT));
    }
}
