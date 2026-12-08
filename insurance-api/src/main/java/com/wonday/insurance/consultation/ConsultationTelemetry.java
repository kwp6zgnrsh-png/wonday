package com.wonday.insurance.consultation;

import java.math.BigDecimal;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

/** Privacy-minimal structured logs. Never accepts prompts, answers, facts, exception text, or customer IDs. */
@Component
public class ConsultationTelemetry {
    private static final Logger LOG=LoggerFactory.getLogger(ConsultationTelemetry.class);
    private final ConsultationProperties properties;
    public ConsultationTelemetry(ConsultationProperties properties) { this.properties=properties; }
    public Run start() { return new Run(true,properties); }
    static Run noop() { return new Run(false,new ConsultationProperties()); }
    public static final class Run {
        private final boolean enabled;private final ConsultationProperties properties;
        private final String requestId=UUID.randomUUID().toString();private final long started=System.nanoTime();
        private long inputTokens,outputTokens;private int modelCalls,toolCalls;private boolean usageKnown=true;private String guardOutcome="NOT_RUN";private String guardReason="NOT_RUN";
        Run(boolean enabled,ConsultationProperties properties) {this.enabled=enabled;this.properties=properties;}
        void model(ChatResponse response,long elapsed) {
            modelCalls++;
            var usage=response==null?null:response.getMetadata().getUsage();
            if(usage==null || usage.getPromptTokens()==null || usage.getCompletionTokens()==null || usage.getTotalTokens()==null || usage.getTotalTokens()==0) usageKnown=false;
            else {inputTokens+=usage.getPromptTokens();outputTokens+=usage.getCompletionTokens();}
            if(enabled) LOG.info("consultation_model requestId={} call={} durationMs={} usageAvailable={}",requestId,modelCalls,elapsed/1_000_000,usageKnown);
        }
        void tool(String tool,String outcome,long elapsed) {
            toolCalls++;
            if(enabled) LOG.info("consultation_tool requestId={} tool={} outcome={} durationMs={}",requestId,tool,outcome,elapsed/1_000_000);
        }
        void guard(String outcome) { guard(outcome,outcome); }
        void guard(String outcome,String reason) { guardOutcome=outcome;guardReason=reason; if(enabled) LOG.info("consultation_guard requestId={} outcome={} reason={}",requestId,outcome,reason); }
        String guardReason() { return guardReason; }
        String guardOutcome() { return guardOutcome; }
        void finish(String outcome) {
            BigDecimal estimated=null;
            if(usageKnown && properties.getInputUsdPerMillion().signum()>0 && properties.getOutputUsdPerMillion().signum()>0)
                estimated=properties.getInputUsdPerMillion().multiply(BigDecimal.valueOf(inputTokens))
                    .add(properties.getOutputUsdPerMillion().multiply(BigDecimal.valueOf(outputTokens))).movePointLeft(6);
            if(enabled) LOG.info("consultation_request requestId={} outcome={} durationMs={} modelCalls={} toolCalls={} usageAvailable={} inputTokens={} outputTokens={} estimatedUsd={}",
                requestId,outcome,(System.nanoTime()-started)/1_000_000,modelCalls,toolCalls,usageKnown,usageKnown?inputTokens:null,usageKnown?outputTokens:null,estimated);
        }
    }
}
