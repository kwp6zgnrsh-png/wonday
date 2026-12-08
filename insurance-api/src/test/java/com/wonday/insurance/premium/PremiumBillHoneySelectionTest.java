package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("보험료 최초 꿀머니 선택의 보존")
class PremiumBillHoneySelectionTest {
	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);
	private static final String ACCOUNT = "22222222-2222-4222-8222-222222222222";
	private static final String GRANT = "33333333-3333-4333-8333-333333333333";
	private static final String NEW_GRANT = "44444444-4444-4444-8444-444444444444";
	private static final String TOKEN = "55555555-5555-4555-8555-555555555555";
	private static final String NEW_TOKEN = "66666666-6666-4666-8666-666666666666";

	@ParameterizedTest
	@ValueSource(longs = {0L, 3_000L, 11_600L})
	void preservesSelectionAcrossRecoveryAndGrantReplacement(long honey) {
		PremiumBill bill = ready();
		bill.startPayment("7", ACCOUNT, GRANT, TOKEN, NOW.plusSeconds(60), NOW, honey);
		assertThat(bill.getHoneyAmount()).isEqualTo(honey);
		assertThat(bill.getCashAmount()).isEqualTo(11_600L - honey);
		bill.claimForRecovery(NEW_TOKEN, NOW.plusSeconds(121), NOW.plusSeconds(61));
		assertThat(bill.getHoneyAmount()).isEqualTo(honey);
		bill.reopenWithNextAttempt(NEW_TOKEN, 1L, 2L, GRANT, NEW_GRANT, NOW.plusSeconds(62));
		// 기존 호출부가 사용액을 생략해도 전액 현금으로 바뀌지 않는다.
		bill.startPayment("7", ACCOUNT, NEW_GRANT, TOKEN, NOW.plusSeconds(124), NOW.plusSeconds(64));
		assertThat(bill.getHoneyAmount()).isEqualTo(honey);
		assertThat(bill.getPaymentAttemptNumber()).isEqualTo(2L);
	}

	@Test
	void forbidsChangingSplitAfterOldAttemptWasBlocked() {
		PremiumBill bill = ready();
		bill.startPayment("7", ACCOUNT, GRANT, TOKEN, NOW.plusSeconds(60), NOW, 3_000L);
		bill.reopenWithNextAttempt(TOKEN, 1L, 2L, GRANT, NEW_GRANT, NOW.plusSeconds(1));
		assertThatThrownBy(() -> bill.startPayment("7", ACCOUNT, NEW_GRANT, NEW_TOKEN,
			NOW.plusSeconds(63), NOW.plusSeconds(3), 0L)).isInstanceOf(IllegalStateException.class);
		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getGrantRef()).isNull();
		assertThat(bill.getHoneyAmount()).isEqualTo(3_000L);
	}

	@ParameterizedTest
	@ValueSource(longs = {-1L, 11_601L, Long.MAX_VALUE})
	void invalidSelectionDoesNotMutateBill(long honey) {
		PremiumBill bill = ready();
		assertThatThrownBy(() -> bill.startPayment("7", ACCOUNT, GRANT, TOKEN,
			NOW.plusSeconds(60), NOW, honey)).isInstanceOf(IllegalArgumentException.class);
		assertThat(bill.getSelectedHoneyAmount()).isNull();
		assertThat(bill.getStatus()).isEqualTo(PremiumBill.Status.READY);
		assertThat(bill.getRequestedAt()).isNull();
	}

	@Test
	void invalidLeaseDoesNotFreezeSelection() {
		PremiumBill bill = ready();
		assertThatThrownBy(() -> bill.startPayment("7", ACCOUNT, GRANT, TOKEN, NOW, NOW, 3_000L))
			.isInstanceOf(IllegalArgumentException.class);
		assertThat(bill.getSelectedHoneyAmount()).isNull();
		bill.startPayment("7", ACCOUNT, GRANT, TOKEN, NOW.plusSeconds(60), NOW, 11_600L);
		assertThat(bill.getHoneyAmount()).isEqualTo(11_600L);
	}

	private PremiumBill ready() {
		return PremiumBill.create(42L, new PremiumBillScheduleItem(1, 11_600L, NOW.minusDays(1)), NOW.minusDays(2));
	}
}
