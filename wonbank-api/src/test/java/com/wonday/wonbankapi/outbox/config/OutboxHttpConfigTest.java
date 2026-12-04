package com.wonday.wonbankapi.outbox.config;

import static org.assertj.core.api.Assertions.*;

import java.net.http.HttpClient;
import java.time.Duration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

@DisplayName("outbox HTTP 클라이언트 설정 단위 테스트")
class OutboxHttpConfigTest {

	private final OutboxHttpConfig config = new OutboxHttpConfig();

	@Test
	@DisplayName("연결 제한 시간을 적용하고 리다이렉트를 차단한다")
	void configuresTimeoutAndDisablesRedirects() {
		try (HttpClient client = config.outboxHttpClient(3L, 5L)) {
			assertThat(client.connectTimeout()).contains(Duration.ofSeconds(3));

			assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
		}
	}

	@ParameterizedTest
	@CsvSource({"0, 5", "-1, 5", "31, 60", "6, 5"})
	@DisplayName("연결 제한 시간이 범위를 벗어나거나 전체 요청 제한 시간보다 길면 거절한다")
	void rejectsInvalidConnectTimeout(long connectTimeoutSeconds, long requestTimeoutSeconds) {
		assertThatThrownBy(() -> config.outboxHttpClient(connectTimeoutSeconds, requestTimeoutSeconds)).isInstanceOf(
			IllegalStateException.class);
	}
}