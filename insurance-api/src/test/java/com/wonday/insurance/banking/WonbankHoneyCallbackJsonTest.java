package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class WonbankHoneyCallbackJsonTest {
    private final ObjectMapper json = new ObjectMapper();
    private final WonbankCallbackJson codec = new WonbankCallbackJson(json);

    @Test
    void keepsLegacyCashShapeAndIncludesHoneyInV2Fingerprint() {
        var first = event(2, 3000L);
        var second = event(2, 4000L);
        assertThat(codec.read(codec.encode(first))).isEqualTo(first);
        assertThat(codec.fingerprint(first)).isNotEqualTo(codec.fingerprint(second));
        String legacy = codec.encode(event(1, 0L));
        assertThat(json.readTree(legacy).size()).isEqualTo(14);
        assertThat(json.readTree(legacy).has("honeyAmount")).isFalse();
        assertThat(codec.read(legacy)).isEqualTo(event(1, 0L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "-1", "11601", "3000.0", "\"3000\""})
    void rejectsMalformedV2Honey(String token) {
        ObjectNode body = (ObjectNode) json.readTree(codec.encode(event(2, 3000L)));
        body.set("honeyAmount", json.readTree(token));
        assertThatThrownBy(() -> codec.read(body.toString())).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    private WonbankTransactionSucceededEvent event(int version, long honey) {
        OffsetDateTime time = OffsetDateTime.parse("2026-12-06T10:00:00+09:00");
        return new WonbankTransactionSucceededEvent(version, "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
            "TRANSACTION_SUCCEEDED", time, "INSURANCE", "44444444-4444-4444-8444-444444444444", "PREMIUM",
            "premium:42:1", "22222222-2222-4222-8222-222222222222", "55555555-5555-4555-8555-555555555555",
            11600L, "KRW", "SUCCEEDED", time, honey);
    }
}
