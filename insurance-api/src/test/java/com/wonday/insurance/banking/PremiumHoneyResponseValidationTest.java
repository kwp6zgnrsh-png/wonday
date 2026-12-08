package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.function.Supplier;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class PremiumHoneyResponseValidationTest {
    private static final String ACCOUNT = "22222222-2222-4222-8222-222222222222";
    private static final String GRANT = "33333333-3333-4333-8333-333333333333";

    @ParameterizedTest
    @ValueSource(strings = {"3000", "MISSING", "null", "0", "4000", "-1", "11601", "3000.0", "\"3000\"", "9223372036854775808"})
    void allResultChannelsValidateSelectedHoney(String token) {
        String field = token.equals("MISSING") ? "" : ", \"honeyAmount\": " + token;
        String common = """
            "transactionRef":"44444444-4444-4444-8444-444444444444",
            "sourceAccountRef":"22222222-2222-4222-8222-222222222222",
            "amount":11600,"currency":"KRW","completedAt":"2026-12-06T10:00:00+09:00"
            """ + field;
        String payment = "{\"contractId\":42,\"installmentNumber\":1,\"insurerAccountRef\":\"55555555-5555-4555-8555-555555555555\"," + common + "}";
        String query = "{\"transactionType\":\"PREMIUM\",\"businessReference\":\"premium:42:1\","
            + "\"destinationAccountRef\":\"55555555-5555-4555-8555-555555555555\","
            + "\"status\":\"SUCCEEDED\",\"failureCode\":null,\"requestedAt\":\"2026-12-06T09:00:00+09:00\"," + common + "}";
        String resolution = "{\"contractId\":42,\"installmentNumber\":1,\"attemptNumber\":1,"
            + "\"status\":\"PAID\",\"nextAttemptNumber\":null,\"payment\":" + payment + "}";
        WonbankHttpClient http = mock(WonbankHttpClient.class);
        when(http.post(eq("/api/internal/premium-payments"), anyString())).thenReturn(new WonbankHttpResponse(200, payment));
        when(http.post(eq("/api/internal/premium-payments/resolve"), anyString())).thenReturn(new WonbankHttpResponse(200, resolution));
        when(http.get(anyString())).thenReturn(new WonbankHttpResponse(200, query));
        ObjectMapper json = new ObjectMapper();
        var request = new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT, 11600L, 1L, 3000L);
        java.util.List<Supplier<?>> channels = java.util.List.of(
            () -> new WonbankPremiumPaymentClient(http, json).pay(request, ACCOUNT),
            () -> new WonbankPremiumTransactionQueryClient(http, json).find(request, ACCOUNT),
            () -> new WonbankPremiumPaymentResolutionClient(http, json).resolve(request, ACCOUNT));
        for (Supplier<?> channel : channels) {
            if (token.equals("3000")) assertThatCode(channel::get).doesNotThrowAnyException();
            else assertThatThrownBy(channel::get).isInstanceOf(WonbankCommunicationException.class);
        }
    }
}
