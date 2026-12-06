package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;


/* kwp6zgnrsh */
@DisplayName("보험료 12회 납부 일정 계산 단위 테스트")
class PremiumBillingScheduleTest {

	private static final ZoneOffset KOREA_OFFSET = ZoneOffset.ofHours(9);

	private static final PremiumBillingTerms TERMS = new PremiumBillingTerms(139_000L, 12, 11, 11_600L, 11_400L);

	@Test
	@DisplayName("12개 회차를 순서대로 생성하고 합계는 연 보험료와 같다")
	void generatesTwelveInstallments() {
		LocalDateTime acceptedAtUtc = toUtc("2026-01-15T10:00:00");

		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(acceptedAtUtc, TERMS);

		assertThat(schedule).hasSize(12);

		assertThat(schedule).extracting(PremiumBillScheduleItem::installmentNumber)
			.containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);

		assertThat(schedule.subList(0, 11)).extracting(PremiumBillScheduleItem::amount).containsOnly(11_600L);

		assertThat(schedule.getLast().amount()).isEqualTo(11_400L);

		long total = schedule.stream().mapToLong(PremiumBillScheduleItem::amount).sum();

		assertThat(total).isEqualTo(139_000L);
	}

	@Test
	@DisplayName("1회차 납부 예정일은 가입 시각이다")
	void firstInstallmentStartsAtEnrollment() {
		LocalDateTime acceptedAtUtc = toUtc("2026-12-06T02:30:45.123456");

		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(acceptedAtUtc, TERMS);

		assertThat(schedule.getFirst().dueAtUtc()).isEqualTo(acceptedAtUtc);
	}

	@ParameterizedTest
	@CsvSource({"2026-01-31T10:00:00, 2026-02-28T10:00:00, 2026-03-31T10:00:00",
		"2024-01-31T10:00:00, 2024-02-29T10:00:00, 2024-03-31T10:00:00",
		"2026-03-31T10:00:00, 2026-04-30T10:00:00, 2026-05-31T10:00:00"})
	@DisplayName("없는 날짜는 말일로 조정하고 다음 달에는 최초 가입일로 복귀한다")
	void calculatesEachMonthFromOriginalEnrollment(String acceptedAtKorea, String secondDueAtKorea,
		String thirdDueAtKorea) {
		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(toUtc(acceptedAtKorea), TERMS);

		assertThat(schedule.get(1).dueAtUtc()).isEqualTo(toUtc(secondDueAtKorea));

		assertThat(schedule.get(2).dueAtUtc()).isEqualTo(toUtc(thirdDueAtKorea));
	}

	@Test
	@DisplayName("가입일의 UTC 날짜가 전날이어도 한국 날짜를 기준으로 계산한다")
	void usesKoreaCalendarInsteadOfUtcCalendar() {
		// 한국 1월 1일 00:30은 UTC로 전년도 12월 31일이다.
		LocalDateTime acceptedAtUtc = toUtc("2026-01-01T00:30:00");

		assertThat(acceptedAtUtc).isEqualTo(LocalDateTime.of(2025, 12, 31, 15, 30));

		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(acceptedAtUtc, TERMS);

		assertThat(schedule.get(1).dueAtUtc()).isEqualTo(toUtc("2026-02-01T00:30:00"));

		assertThat(schedule.getLast().dueAtUtc()).isEqualTo(toUtc("2026-12-01T00:30:00"));
	}

	@Test
	@DisplayName("연도를 넘어도 같은 한국 날짜와 시각을 유지한다")
	void crossesYearBoundary() {
		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(toUtc("2026-12-15T23:45:12.345678"),
			TERMS);

		assertThat(schedule.get(1).dueAtUtc()).isEqualTo(toUtc("2027-01-15T23:45:12.345678"));

		assertThat(schedule.getLast().dueAtUtc()).isEqualTo(toUtc("2027-11-15T23:45:12.345678"));
	}

	@Test
	@DisplayName("마지막 회차가 다음 해 2월이면 해당 연도의 윤년 여부를 반영한다")
	void handlesLeapFebruaryAtFinalInstallment() {
		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(toUtc("2023-03-31T10:00:00"), TERMS);

		assertThat(schedule.getLast().dueAtUtc()).isEqualTo(toUtc("2024-02-29T10:00:00"));
	}

	@Test
	@DisplayName("DB에 저장할 시각은 마이크로초 단위로 절삭한다")
	void truncatesSubMicrosecondPrecision() {
		LocalDateTime acceptedAtUtc = toUtc("2026-01-15T10:00:00.123456789");

		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(acceptedAtUtc, TERMS);

		assertThat(schedule.getFirst().dueAtUtc()).isEqualTo(toUtc("2026-01-15T10:00:00.123456"));

		assertThat(schedule.get(1).dueAtUtc()).isEqualTo(toUtc("2026-02-15T10:00:00.123456"));
	}

	@Test
	@DisplayName("반환된 일정 목록은 외부에서 추가 변경할 수 없다")
	void returnsImmutableSchedule() {
		List<PremiumBillScheduleItem> schedule = PremiumBillingSchedule.calculate(toUtc("2026-01-15T10:00:00"), TERMS);

		assertThatThrownBy(() -> schedule.add(schedule.getFirst())).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	@DisplayName("회차 계산 결과가 MySQL 시각 범위를 넘으면 거절한다")
	void rejectsScheduleOutsideDatabaseRange() {
		assertThatThrownBy(() -> PremiumBillingSchedule.calculate(toUtc("9999-12-31T10:00:00"), TERMS)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("가입 시각 자체가 MySQL 시각 범위를 벗어나면 거절한다")
	void rejectsEnrollmentOutsideDatabaseRange() {
		assertThatThrownBy(
			() -> PremiumBillingSchedule.calculate(LocalDateTime.of(999, 12, 31, 0, 0), TERMS)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@CsvSource({"139001, 12, 11, 11600, 11400", "139000, 11, 11, 11600, 11400", "139000, 12, 10, 11600, 11400",
		"139000, 12, 11, 0, 11400", "139000, 12, 11, 11600, 0", "0, 12, 11, 11600, 11400"})
	@DisplayName("총액 또는 분납 조건이 잘못되면 거절한다")
	void rejectsInvalidTerms(long annualAmount, int installmentCount, int regularCount, long regularAmount,
		long finalAmount) {
		assertThatThrownBy(() -> new PremiumBillingTerms(annualAmount, installmentCount, regularCount, regularAmount,
			finalAmount)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("보험료 합계 계산이 long 범위를 넘으면 거절한다")
	void rejectsAmountOverflow() {
		assertThatThrownBy(() -> new PremiumBillingTerms(Long.MAX_VALUE, 12, 11, Long.MAX_VALUE, 1L)).isInstanceOf(
			IllegalArgumentException.class);
	}

	private LocalDateTime toUtc(String koreaTime) {
		return LocalDateTime.parse(koreaTime)
			.atOffset(KOREA_OFFSET)
			.withOffsetSameInstant(ZoneOffset.UTC)
			.toLocalDateTime();
	}
}