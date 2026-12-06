package com.wonday.insurance.premium;

import java.time.LocalDateTime;
import java.util.Objects;

/* kwp6zgnrsh */
record PremiumBillScheduleItem(
	int installmentNumber,
	long amount,
	LocalDateTime dueAtUtc
) {

	PremiumBillScheduleItem {
		if (installmentNumber < 1
			|| installmentNumber > 12
			|| amount <= 0) {
			throw new IllegalArgumentException(
				"유효한 납부 회차와 금액이 필요합니다."
			);
		}

		Objects.requireNonNull(
			dueAtUtc,
			"납부 예정 시각이 필요합니다."
		);
	}
}