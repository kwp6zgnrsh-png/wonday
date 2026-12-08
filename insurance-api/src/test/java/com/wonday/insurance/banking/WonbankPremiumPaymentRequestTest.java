package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import tools.jackson.databind.ObjectMapper;

@DisplayName("보험료 수납 요청의 꿀머니 사용액")
class WonbankPremiumPaymentRequestTest {
	private static final String GRANT = "33333333-3333-4333-8333-333333333333";

	@Test
	void existingCallsRemainCashOnly() {
		assertThat(new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT, 11_600L).honeyAmount()).isZero();
		assertThat(new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT, 11_600L, 2L).honeyAmount()).isZero();
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, 3_000L, 11_600L})
	void serializesExactSplit(long honeyAmount) {
		var request = new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT, 11_600L, 2L, honeyAmount);
		var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsString(request));
		assertThat(json.get("honeyAmount").asLong()).isEqualTo(honeyAmount);
		assertThat(json.get("amount").asLong()).isEqualTo(11_600L);
		assertThat(json.get("attemptNumber").asLong()).isEqualTo(2L);
		assertThat(request.cashAmount()).isEqualTo(11_600L - honeyAmount);
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L, 11_601L, Long.MAX_VALUE})
	void rejectsInvalidHoney(long honeyAmount) {
		assertThatThrownBy(() -> new WonbankPremiumPaymentRequest(42L, 1L, "7", GRANT, 11_600L, 1L, honeyAmount))
			.isInstanceOf(IllegalArgumentException.class);
	}
}
