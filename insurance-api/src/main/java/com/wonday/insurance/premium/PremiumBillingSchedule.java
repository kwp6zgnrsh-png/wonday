package com.wonday.insurance.premium;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/* kwp6zgnrsh */
final class PremiumBillingSchedule {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	private PremiumBillingSchedule() {
	}

	static List<PremiumBillScheduleItem> calculate(LocalDateTime acceptedAtUtc, PremiumBillingTerms terms) {
		Objects.requireNonNull(acceptedAtUtc, "계약 가입 시각이 필요합니다.");
		Objects.requireNonNull(terms, "보험료 조건이 필요합니다.");

		LocalDateTime normalizedAcceptedAt = acceptedAtUtc.truncatedTo(ChronoUnit.MICROS);

		requireStorableTime(normalizedAcceptedAt);

		OffsetDateTime acceptedAtKorea = normalizedAcceptedAt.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(KOREA_OFFSET);

		List<PremiumBillScheduleItem> schedule = new ArrayList<>(terms.installmentCount());

		for (int index = 0; index < terms.installmentCount(); index++) {
			LocalDateTime dueAtUtc;

			try {
				// 직전 회차가 아니라 최초 가입 시각에 개월 수를 더한다.
				// 1월 31일 → 2월 말일 → 3월 31일로 계산된다.
				dueAtUtc = acceptedAtKorea.plusMonths(index).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
			} catch (DateTimeException exception) {
				throw new IllegalArgumentException("납부 예정일을 계산할 수 없습니다.");
			}

			requireStorableTime(dueAtUtc);

			long amount = index < terms.regularCount() ? terms.regularAmount() : terms.finalAmount();

			schedule.add(new PremiumBillScheduleItem(index + 1, amount, dueAtUtc));
		}

		return List.copyOf(schedule);
	}

	private static void requireStorableTime(LocalDateTime value) {
		if (value.isBefore(MYSQL_MIN) || value.isAfter(MYSQL_MAX)) {
			throw new IllegalArgumentException("납부 예정 시각이 DB 저장 범위를 벗어났습니다.");
		}
	}
}