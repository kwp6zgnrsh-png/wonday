package com.wonday.insurance.consultation;
import static org.assertj.core.api.Assertions.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.*;
import org.springframework.ai.chat.metadata.*;
class ConsultationTelemetryTests {
    @Test void recordsUsageCostAndTimingsWithoutPromptAnswerOrCustomerIds() {
        Logger logger=(Logger)LoggerFactory.getLogger(ConsultationTelemetry.class);
        var appender=new ListAppender<ILoggingEvent>();appender.start();logger.addAppender(appender);
        try {
            var p=new ConsultationProperties();p.setInputUsdPerMillion(new java.math.BigDecimal("1"));p.setOutputUsdPerMillion(new java.math.BigDecimal("2"));
            var run=new ConsultationTelemetry(p).start();
            var response=new ChatResponse(List.of(new Generation(new AssistantMessage("sensitive-customer-answer"))),
                ChatResponseMetadata.builder().usage(new DefaultUsage(10,5)).build());
            run.model(response,3_000_000);run.tool("getClaimPayment","OK",1_000_000);run.guard("PASSED");run.finish("OK");
            String logs=appender.list.stream().map(ILoggingEvent::getFormattedMessage).reduce("",(a,b)->a+"\n"+b);
            assertThat(logs).contains("requestId=","modelCalls=1","toolCalls=1","inputTokens=10","outputTokens=5","estimatedUsd=0.000020")
                .doesNotContain("sensitive-customer-answer","memberId","claimId","apiKey");
        } finally {logger.detachAppender(appender);appender.stop();}
    }
}
