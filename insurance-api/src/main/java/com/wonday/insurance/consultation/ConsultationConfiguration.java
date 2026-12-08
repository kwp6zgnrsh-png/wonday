package com.wonday.insurance.consultation;

import java.time.Duration;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ConsultationProperties.class)
class ConsultationConfiguration {
    @Bean("consultationChatModel")
    @ConditionalOnProperty(prefix = "insurance.consultation-agent", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(name = "consultationChatModel")
    ChatModel consultationChatModel(ConsultationProperties properties, @Value("${OPENAI_API_KEY:}") String apiKey) {
        if (apiKey.isBlank()) throw new IllegalStateException("OPENAI_API_KEY is required when the consultation agent is enabled");
        if (apiKey.startsWith("key_") || apiKey.startsWith("key-") || apiKey.startsWith("proj_")) {
            throw new IllegalStateException("OPENAI_API_KEY must contain a secret API key, not a key or project identifier");
        }
        if (apiKey.contains("...") || apiKey.contains("\u2026") || apiKey.contains("*")) {
            throw new IllegalStateException("OPENAI_API_KEY must contain a complete, unmasked secret API key");
        }
        return OpenAiChatModel.builder().options(OpenAiChatOptions.builder()
            .apiKey(apiKey).model(properties.getModel()).reasoningEffort("none")
            .maxCompletionTokens(1500).parallelToolCalls(false).store(false)
            .timeout(Duration.ofSeconds(properties.getTimeoutSeconds())).maxRetries(0).build()).build();
    }
}
