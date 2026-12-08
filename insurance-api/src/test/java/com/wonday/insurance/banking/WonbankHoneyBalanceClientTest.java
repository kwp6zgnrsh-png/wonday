package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class WonbankHoneyBalanceClientTest {
    @ParameterizedTest
    @ValueSource(strings = {"0", "8000", "null", "-1", "1.0", "\"8000\"", "9223372036854775808"})
    void validatesBalanceWithoutInventingZero(String token) {
        var request = new WonbankAccountGrantVerificationRequest("7", "22222222-2222-4222-8222-222222222222",
            "33333333-3333-4333-8333-333333333333", Purpose.PREMIUM_PAYMENT);
        var json = new ObjectMapper();
        var body = (tools.jackson.databind.node.ObjectNode) json.readTree(json.writeValueAsString(request));
        body.set("balance", json.readTree(token));
        var http = mock(WonbankHttpClient.class);
        when(http.post(anyString(), anyString())).thenReturn(new WonbankHttpResponse(200, body.toString()));
        var client = new WonbankHoneyBalanceClient(http, json);
        if (token.equals("0") || token.equals("8000")) assertThat(client.find(request)).isEqualTo(Long.parseLong(token));
        else assertThatThrownBy(() -> client.find(request)).isInstanceOf(WonbankCommunicationException.class);
        body.put("externalMemberId", "8");
        when(http.post(anyString(), anyString())).thenReturn(new WonbankHttpResponse(200, body.toString()));
        assertThatThrownBy(() -> client.find(request)).isInstanceOf(WonbankCommunicationException.class);
    }
}
