package com.wonday.insurance.consultation;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ConsultationConfigurationTests {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
        .withUserConfiguration(ConsultationConfiguration.class)
        .withPropertyValues("OPENAI_API_KEY=", "insurance.consultation-agent.enabled=false");

    @Test void defaultStartsWithoutApiKeyOrModel() {
        assertThat(new ConsultationProperties().isEnabled()).isFalse();
        runner.run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(ChatModel.class);
            assertThat(context.getBean(ConsultationProperties.class).isEnabled()).isFalse();
        });
    }
    @Test void explicitEnableWithoutKeyFailsWithConfigurationNameOnly() {
        runner.withPropertyValues("insurance.consultation-agent.enabled=true").run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage("OPENAI_API_KEY is required when the consultation agent is enabled");
        });
    }
    @ParameterizedTest
    @ValueSource(strings = {"key_test_identifier", "key-test-identifier", "proj_test_identifier"})
    void identifierIsRejectedBeforeCreatingModelWithoutEchoingItsValue(String identifier) {
        runner.withPropertyValues("insurance.consultation-agent.enabled=true", "OPENAI_API_KEY=" + identifier).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage(
                "OPENAI_API_KEY must contain a secret API key, not a key or project identifier");
            assertThat(context.getStartupFailure().getMessage()).doesNotContain(identifier);
        });
    }
    @ParameterizedTest
    @ValueSource(strings = {"sk-test...masked", "sk-test\u2026masked", "sk-test***masked"})
    void maskedDisplayIsRejectedBeforeCreatingModelWithoutEchoingItsValue(String maskedValue) {
        runner.withPropertyValues("insurance.consultation-agent.enabled=true", "OPENAI_API_KEY=" + maskedValue).run(context -> {
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).hasRootCauseMessage(
                "OPENAI_API_KEY must contain a complete, unmasked secret API key");
            assertThat(context.getStartupFailure().getMessage()).doesNotContain(maskedValue);
        });
    }
    @Test void configurationLimitsCannotBeUnbounded() {
        runner.withPropertyValues("insurance.consultation-agent.max-model-calls=100").run(context -> assertThat(context).hasFailed());
    }
}
