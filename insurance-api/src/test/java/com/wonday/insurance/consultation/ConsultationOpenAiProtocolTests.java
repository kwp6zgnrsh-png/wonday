package com.wonday.insurance.consultation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.sun.net.httpserver.HttpServer;
import com.wonday.insurance.claim.ClaimConsultationReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ConsultationOpenAiProtocolTests {
    @Test void actualOpenAiAdapterSendsToolsThenToolResultsWithoutExternalApi() throws Exception {
        var json = new ObjectMapper();
        List<JsonNode> requests = new ArrayList<>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(json.readTree(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String message = requests.size() == 1 ? """
                {"role":"assistant","content":null,"tool_calls":[{"id":"p1","type":"function","function":{"name":"getClaimProgress","arguments":"{\\"claimId\\":11}"}}]}
                """ : "{\"role\":\"assistant\",\"content\":\"11번 청구는 심사 중입니다.\"}";
            String body = "{\"id\":\"chatcmpl-local\",\"object\":\"chat.completion\",\"created\":1800000000,\"model\":\"gpt-5.4-mini\",\"choices\":[{\"index\":0,\"message\":"
                + message + ",\"finish_reason\":\"" + (requests.size() == 1 ? "tool_calls" : "stop") + "\"}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":10,\"total_tokens\":20}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
        });
        server.start();
        try {
            ChatModel model = OpenAiChatModel.builder().options(OpenAiChatOptions.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1").apiKey("local-protocol-test")
                .model("gpt-5.4-mini").reasoningEffort("none").maxCompletionTokens(1500).store(false)
                .timeout(Duration.ofSeconds(5)).maxRetries(0).build()).build();
            ChatModel observed = prompt -> {
                try { return model.call(prompt); }
                catch (RuntimeException exception) { throw new AssertionError("Local mock adapter failed after requests=" + requests.size(), exception); }
            };
            var beans = new DefaultListableBeanFactory(); beans.registerSingleton("model", observed);
            var reader = mock(ClaimConsultationReader.class);
            when(reader.progress(7L, 11L)).thenReturn(new ClaimConsultationReader.Progress(ConsultationServiceTests.claim(11, "REVIEWING"), null, "CANCELLED", "WEATHER"));
            var properties = new ConsultationProperties(); properties.setEnabled(true);
            var service = new ConsultationService(properties, beans.getBeanProvider(ChatModel.class), reader, ConsultationServiceTests.CLOCK);
            var response = service.consult(7L, new ConsultationRequest("11번 청구 상태", null));
            assertThat(response.evidence()).hasSize(1);
            assertThat(requests).hasSize(2);
            assertThat(requests.getFirst().get("model").stringValue()).isEqualTo("gpt-5.4-mini");
            assertThat(requests.getFirst().get("tools").size()).isEqualTo(4);
            assertThat(requests.getFirst().get("store").booleanValue()).isFalse();
            assertThat(requests.getFirst().toString()).doesNotContain("local-protocol-test", "memberId");
            assertThat(requests.getLast().get("messages").toString()).contains("REVIEWING", "tool_call_id");
        } finally { server.stop(0); }
    }
}
