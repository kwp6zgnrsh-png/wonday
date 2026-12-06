package com.wonday.insurance.payout;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.stream.Collectors;
import java.util.stream.LongStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("기존 승인 청구 지급 행 이관 Runner 단위 테스트")
class InsurancePayoutBackfillRunnerTest {

	@Mock
	private InsurancePayoutBackfillService backfill;

	@Test
	@DisplayName("지정한 청구 ID만 중복을 제거하고 오름차순으로 처리한다")
	void processesOnlySpecifiedDistinctIds() {
		InsurancePayoutBackfillRunner runner = new InsurancePayoutBackfillRunner(backfill, " 30,10,20,10 ");

		runner.run(new DefaultApplicationArguments(new String[0]));

		InOrder order = inOrder(backfill);

		order.verify(backfill).backfillConfirmedUnpaidClaim(10L);
		order.verify(backfill).backfillConfirmedUnpaidClaim(20L);
		order.verify(backfill).backfillConfirmedUnpaidClaim(30L);

		verifyNoMoreInteractions(backfill);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "0", "-1", "+1", "01", "1.0", "0x10", "1 2", "1,", ",1", "1,,2",
		"9223372036854775808"})
	@DisplayName("잘못된 대상 목록은 이관 서비스를 호출하기 전에 거절한다")
	void rejectsInvalidIds(String ids) {
		assertThatThrownBy(() -> new InsurancePayoutBackfillRunner(backfill, ids)).isInstanceOf(
			IllegalArgumentException.class);

		verifyNoInteractions(backfill);
	}

	@Test
	@DisplayName("중복 제거 후 대상 청구가 1000건을 초과하면 거절한다")
	void rejectsTooManyClaims() {
		String ids = LongStream.rangeClosed(1L, 1001L).mapToObj(Long::toString).collect(Collectors.joining(","));

		assertThatThrownBy(() -> new InsurancePayoutBackfillRunner(backfill, ids)).isInstanceOf(
			IllegalArgumentException.class).hasMessageContaining("1000");

		verifyNoInteractions(backfill);
	}

	@Test
	@DisplayName("중간 청구 이관이 실패하면 예외를 전달하고 이후 대상은 실행하지 않는다")
	void stopsAfterFailure() {
		InsurancePayoutBackfillRunner runner = new InsurancePayoutBackfillRunner(backfill, "10,20,30");

		RuntimeException failure = new IllegalStateException("지급 완료 이력 대조 필요");

		doReturn(100L).when(backfill).backfillConfirmedUnpaidClaim(10L);

		doThrow(failure).when(backfill).backfillConfirmedUnpaidClaim(20L);

		assertThatThrownBy(() -> runner.run(new DefaultApplicationArguments(new String[0]))).isSameAs(failure);

		InOrder order = inOrder(backfill);

		order.verify(backfill).backfillConfirmedUnpaidClaim(10L);
		order.verify(backfill).backfillConfirmedUnpaidClaim(20L);

		verify(backfill, never()).backfillConfirmedUnpaidClaim(30L);
		verifyNoMoreInteractions(backfill);
	}
}