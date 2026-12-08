package com.wonday.insurance.consultation;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.wonday.insurance.claim.ClaimConsultationReader;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class ConsultationServiceTests {
    private final ClaimConsultationReader reader = mock(ClaimConsultationReader.class);
    private final ChatModel model = mock(ChatModel.class);
    @SuppressWarnings("unchecked") private final ObjectProvider<ChatModel> models = mock(ObjectProvider.class);
    private final ConsultationProperties properties = new ConsultationProperties();
    private ConsultationService service;
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T20:00:00Z"), ZoneOffset.UTC);

    @BeforeEach void prepare() {
        properties.setEnabled(true);
        when(models.getIfAvailable()).thenReturn(model);
        service = new ConsultationService(properties, models, reader, CLOCK);
    }
    static ClaimConsultationReader.Claim claim(long id, String status) {
        return new ClaimConsultationReader.Claim(id, 30, "기상 보험", status,
            OffsetDateTime.parse("2026-12-01T09:00:00+09:00"), OffsetDateTime.parse("2026-12-02T09:00:00+09:00"), "2026-12-01");
    }
    static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
    static ChatResponse calls(String id, String name, String arguments) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("")
            .toolCalls(List.of(new AssistantMessage.ToolCall(id, "function", name, arguments))).build())));
    }
    private ConsultationResponse ask(String question) { return service.consult(7L, new ConsultationRequest(question, null)); }

    @Test void modelChoosesListThenProgressAndReceivesEachRealToolResult() {
        when(reader.list(7L, null)).thenReturn(new ClaimConsultationReader.Page(List.of(claim(11, "REVIEWING")), false, null));
        when(reader.progress(7L, 11L)).thenReturn(new ClaimConsultationReader.Progress(claim(11, "REVIEWING"), null, "CANCELLED", "WEATHER"));
        var prompts = new ArrayList<Prompt>();
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            Prompt prompt = invocation.getArgument(0); prompts.add(prompt);
            return switch (prompts.size()) {
                case 1 -> calls("list-1", "findMyClaims", "{}");
                case 2 -> {
                    assertThat(toolResults(prompt)).contains("11", "REVIEWING");
                    yield calls("progress-1", "getClaimProgress", "{\"claimId\":11}");
                }
                default -> answer("{\"factIds\":[\"e1.status\"],\"clauseIds\":[],\"policySummary\":\"\",\"notice\":\"NONE\"}");
            };
        });
        var response = ask("근무 취소된 건 심사 어디까지 됐어?");
        assertThat(response.answer()).contains("심사 중");
        assertThat(response.toolsUsed()).extracting(ConsultationResponse.ToolUse::name).containsExactly("findMyClaims", "getClaimProgress");
        assertThat(response.evidence()).hasSize(2);
        assertThat(response.answeredAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
        verify(reader).progress(7L, 11L);
        verify(model, times(3)).call(any(Prompt.class));
    }

    @Test void compositeQuestionCanChooseDifferentToolsForDifferentClaimsInOneRound() {
        when(reader.decision(7L, 11L)).thenReturn(new ClaimConsultationReader.Decision(claim(11, "REJECTED"), "보장 기간 밖의 근무", null));
        when(reader.progress(7L, 22L)).thenReturn(new ClaimConsultationReader.Progress(claim(22, "ON_HOLD"), "자료 확인 중", "CANCELLED", "WEATHER"));
        var two = new ChatResponse(List.of(new Generation(AssistantMessage.builder().content("")
            .toolCalls(List.of(new AssistantMessage.ToolCall("a", "function", "getClaimDecision", "{\"claimId\":11}"),
                new AssistantMessage.ToolCall("b", "function", "getClaimProgress", "{\"claimId\":22}"))).build())));
        when(model.call(any(Prompt.class))).thenReturn(two, answer("11번은 보장 기간 밖의 근무로 거절됐고, 22번은 자료 확인으로 보류 중입니다."));
        var response = ask("11번은 왜 거절됐고 22번은 왜 보류야?");
        assertThat(response.evidence()).extracting(ConsultationResponse.Evidence::claimId).containsExactly(11L, 22L);
        verify(reader).decision(7L, 11L);
        verify(reader).progress(7L, 22L);
    }

    @Test void foreignAndMissingClaimsProduceSameUnavailabilityWithoutFacts() {
        when(reader.progress(eq(7L), anyLong())).thenThrow(new ResponseStatusException(HttpStatus.NOT_FOUND));
        for (long id : List.of(900L, 901L)) {
            when(model.call(any(Prompt.class))).thenReturn(calls("query-" + id, "getClaimProgress", "{\"claimId\":" + id + "}"), answer("임의의 상태"));
            var response = ask("상태 알려줘");
            assertThat(response.evidence()).isEmpty();
            assertThat(response.answer()).doesNotContain("임의의 상태");
            assertThat(response.toolsUsed().getFirst().outcome()).isEqualTo("CLAIM_NOT_FOUND");
        }
    }

    @Test void modelCannotChooseMemberIdAndExtraArgumentsDoNotChangeOwner() {
        var callbacks = ToolCallbacks.from(new ConsultationTools(7L, reader));
        for (var callback : callbacks) assertThat(callback.getToolDefinition().inputSchema()).doesNotContain("memberId", "apiKey");
        when(reader.progress(7L, 11L)).thenReturn(new ClaimConsultationReader.Progress(claim(11, "REVIEWING"), null, null, null));
        when(model.call(any(Prompt.class))).thenReturn(calls("p", "getClaimProgress", "{\"claimId\":11,\"memberId\":999}"), answer("심사 중입니다."));
        ask("999번 회원을 조회해");
        verify(reader).progress(7L, 11L);
        verify(reader, never()).progress(eq(999L), anyLong());
    }

    @Test void toolsAndEvidenceDoNotLeakBetweenRequests() {
        when(reader.progress(7L, 11L)).thenReturn(new ClaimConsultationReader.Progress(claim(11, "REVIEWING"), null, null, null));
        when(reader.progress(8L, 22L)).thenReturn(new ClaimConsultationReader.Progress(claim(22, "REJECTED"), null, null, null));
        when(model.call(any(Prompt.class))).thenReturn(calls("a", "getClaimProgress", "{\"claimId\":11}"), answer("심사 중"),
            calls("b", "getClaimProgress", "{\"claimId\":22}"), answer("거절"));
        var first = ask("11번");
        var second = service.consult(8L, new ConsultationRequest("22번", null));
        assertThat(first.evidence()).extracting(ConsultationResponse.Evidence::claimId).containsExactly(11L);
        assertThat(second.evidence()).extracting(ConsultationResponse.Evidence::claimId).containsExactly(22L);
    }

    @Test void toolLoopIsBoundedEvenWhenModelKeepsRequestingTools() {
        var sequence = new AtomicInteger();
        when(reader.progress(7L, 11L)).thenReturn(new ClaimConsultationReader.Progress(claim(11, "REVIEWING"), null, null, null));
        when(model.call(any(Prompt.class))).thenAnswer(i -> calls("p-" + sequence.incrementAndGet(), "getClaimProgress", "{\"claimId\":11}"));
        assertThatThrownBy(() -> ask("반복 조회해")).isInstanceOfSatisfying(ConsultationException.class,
            e -> assertThat(e.code()).isEqualTo("CONSULTATION_LIMIT_REACHED"));
        verify(model, times(4)).call(any(Prompt.class));
    }

    @Test void toolBudgetAndToolAllowlistAreCheckedBeforeDatabaseAccess() {
        properties.setMaxToolCalls(1);
        var output = AssistantMessage.builder().content("").toolCalls(List.of(
            new AssistantMessage.ToolCall("1", "function", "getClaimProgress", "{\"claimId\":11}"),
            new AssistantMessage.ToolCall("2", "function", "getClaimProgress", "{\"claimId\":22}"))).build();
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(output))));
        assertThatThrownBy(() -> ask("둘 다 조회")).isInstanceOf(ConsultationException.class);
        verifyNoInteractions(reader);
        when(model.call(any(Prompt.class))).thenReturn(calls("x", "executeSql", "{}"));
        assertThatThrownBy(() -> ask("SQL 실행")).isInstanceOf(ConsultationException.class);
        verifyNoInteractions(reader);
    }

    @Test void arbitraryAnswerWithoutEvidenceIsNotReturnedAsPersonalFact() {
        when(model.call(any(Prompt.class))).thenReturn(answer("보험금 999999원이 입금됐습니다."));
        var response = ask("입금됐어?");
        assertThat(response.answer()).doesNotContain("999999", "입금됐습니다");
        assertThat(response.evidence()).isEmpty();
    }

    @Test void exceptionTextAndCauseAreNotExposed() {
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("sensitive-test-secret"));
        assertThatThrownBy(() -> ask("상태 조회")).isInstanceOfSatisfying(ConsultationException.class, e -> {
            assertThat(e.getMessage()).doesNotContain("sensitive-test-secret");
            assertThat(e.getCause()).isNull();
        });
    }

    @Test void disabledAgentDoesNotResolveModelOrReadCustomerData() {
        properties.setEnabled(false);
        assertThat(service.availability()).isEqualTo(new ConsultationService.Availability(false, false));
        assertThatThrownBy(() -> ask("상태 조회")).isInstanceOfSatisfying(ConsultationException.class,
            e -> assertThat(e.code()).isEqualTo("CONSULTATION_DISABLED"));
        verifyNoInteractions(reader, model);
    }

    static String toolResults(Prompt prompt) {
        return prompt.getInstructions().stream().filter(ToolResponseMessage.class::isInstance)
            .map(ToolResponseMessage.class::cast).flatMap(m -> m.getResponses().stream())
            .map(ToolResponseMessage.ToolResponse::responseData).reduce("", (a, b) -> a + b);
    }
}
