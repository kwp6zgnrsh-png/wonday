package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.insurance.premium.PremiumBill.Status;

/* kwp6zgnrsh */
@DisplayName("보험료 청구 Entity 단위 테스트")
class PremiumBillTest {

	private static final long CONTRACT_ID = 42L;

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0, 0, 123_456_000);

	private static final LocalDateTime DUE = NOW.plusMonths(1);

	@Test
	@DisplayName("회차별 확정 금액과 예정일로 READY 청구를 생성한다")
	void createsReadyBill() {
		PremiumBill bill = PremiumBill.create(CONTRACT_ID, new PremiumBillScheduleItem(2, 11_600L, DUE), NOW);

		assertThat(bill.getId()).isNull();
		assertThat(bill.getContractId()).isEqualTo(CONTRACT_ID);
		assertThat(bill.getInstallmentNumber()).isEqualTo(2);
		assertThat(bill.getAmount()).isEqualTo(11_600L);
		assertThat(bill.getCurrency()).isEqualTo("KRW");
		assertThat(bill.getDueAt()).isEqualTo(DUE);
		assertThat(bill.getStatus()).isEqualTo(Status.READY);
		assertThat(bill.getCreatedAt()).isEqualTo(NOW);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW);
		assertThat(bill.getVersion()).isZero();
	}

	@Test
	@DisplayName("마지막 회차의 확정 금액을 그대로 저장한다")
	void createsFinalInstallment() {
		PremiumBill bill = PremiumBill.create(CONTRACT_ID, new PremiumBillScheduleItem(12, 11_400L, NOW.plusMonths(11)),
			NOW);

		assertThat(bill.getInstallmentNumber()).isEqualTo(12);
		assertThat(bill.getAmount()).isEqualTo(11_400L);
	}

	@Test
	@DisplayName("생성만으로 출금 요청·성공 결과·선점 정보를 만들지 않는다")
	void startsWithoutPaymentOrLease() {
		PremiumBill bill = PremiumBill.create(CONTRACT_ID, item(), NOW);

		assertThat(bill.getExternalMemberId()).isNull();
		assertThat(bill.getSourceAccountRef()).isNull();
		assertThat(bill.getGrantRef()).isNull();
		assertThat(bill.getRequestedAt()).isNull();

		assertThat(bill.getTransactionRef()).isNull();
		assertThat(bill.getInsurerAccountRef()).isNull();
		assertThat(bill.getCompletedAt()).isNull();

		assertThat(bill.getNextAttemptAt()).isNull();
		assertThat(bill.getLastErrorCode()).isNull();
		assertThat(bill.getLeaseToken()).isNull();
		assertThat(bill.getLeaseUntil()).isNull();
	}

	@Test
	@DisplayName("기존 계약의 지난 납부 예정일도 청구로 생성할 수 있다")
	void acceptsPastDueDate() {
		LocalDateTime pastDue = NOW.minusMonths(1);

		PremiumBill bill = PremiumBill.create(CONTRACT_ID, new PremiumBillScheduleItem(1, 11_600L, pastDue), NOW);

		assertThat(bill.getDueAt()).isEqualTo(pastDue);
		assertThat(bill.getStatus()).isEqualTo(Status.READY);
	}

	@Test
	@DisplayName("납부 예정일과 생성 시각을 마이크로초 단위로 절삭한다")
	void truncatesTimePrecision() {
		PremiumBill bill = PremiumBill.create(CONTRACT_ID, new PremiumBillScheduleItem(2, 11_600L, DUE.plusNanos(789)),
			NOW.plusNanos(789));

		assertThat(bill.getDueAt()).isEqualTo(DUE);
		assertThat(bill.getCreatedAt()).isEqualTo(NOW);
		assertThat(bill.getUpdatedAt()).isEqualTo(NOW);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("계약 ID가 양수가 아니면 거절한다")
	void rejectsInvalidContractId(long contractId) {
		assertThatThrownBy(() -> PremiumBill.create(contractId, item(), NOW)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("납부 일정이 없으면 거절한다")
	void rejectsMissingScheduleItem() {
		assertThatThrownBy(() -> PremiumBill.create(CONTRACT_ID, null, NOW)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("생성 시각이 없으면 거절한다")
	void rejectsMissingCreationTime() {
		assertThatThrownBy(() -> PremiumBill.create(CONTRACT_ID, item(), null)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("납부 예정일이 MySQL 저장 범위를 벗어나면 거절한다")
	void rejectsDueDateOutsideDatabaseRange() {
		LocalDateTime invalid = LocalDateTime.of(10000, 1, 1, 0, 0);

		assertThatThrownBy(
			() -> PremiumBill.create(CONTRACT_ID, new PremiumBillScheduleItem(1, 11_600L, invalid), NOW)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("생성 시각이 MySQL 저장 범위를 벗어나면 거절한다")
	void rejectsCreationTimeOutsideDatabaseRange() {
		LocalDateTime invalid = LocalDateTime.of(999, 12, 31, 0, 0);

		assertThatThrownBy(() -> PremiumBill.create(CONTRACT_ID, item(), invalid)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("문자열 표현에 청구와 계좌 정보를 노출하지 않는다")
	void redactsDetails() {
		PremiumBill bill = PremiumBill.create(CONTRACT_ID, item(), NOW);

		assertThat(bill.toString()).isEqualTo("PremiumBill[REDACTED]");
	}

	private PremiumBillScheduleItem item() {
		return new PremiumBillScheduleItem(2, 11_600L, DUE);
	}
}