package com.wonday.insurance.claim;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.payout.InsurancePayoutExecutionService;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("직원 최종 승인과 보험금 지급 연결 단위 테스트")
class AdminClaimApprovalServiceTest {

	private static final OffsetDateTime UPDATED_AT = OffsetDateTime.parse("2026-12-06T12:00:00+09:00");

	@Mock
	private AdminClaimReviewService review;

	@Mock
	private InsurancePayoutExecutionService payouts;

	private AdminClaimApprovalService service;

	@BeforeEach
	void setUp() {
		service = new AdminClaimApprovalService(review, payouts);
	}

	@Test
	@DisplayName("승인 처리가 정상 반환된 다음 지급 실행을 호출한다")
	void startsPaymentAfterApproval() {
		approve();

		InOrder order = inOrder(review, payouts);

		order.verify(review).approve(1L, "10", "최종 승인", UPDATED_AT, 20L, 30L, 28_460L, "v1");

		order.verify(payouts).executeApproved(10L);
	}

	@Test
	@DisplayName("승인에 실패하면 지급을 시작하지 않는다")
	void doesNotPayWhenApprovalFails() {
		RuntimeException failure = new IllegalStateException("승인 조건 불충족");

		doThrow(failure).when(review).approve(1L, "10", "최종 승인", UPDATED_AT, 20L, 30L, 28_460L, "v1");

		assertThatThrownBy(this::approve).isSameAs(failure);

		verifyNoInteractions(payouts);
	}

	@Test
	@DisplayName("승인 후 지급 실행 오류를 승인 실패로 전달하지 않는다")
	void preservesApprovalWhenPaymentExecutionFails() {
		doThrow(new IllegalStateException("지급 결과 저장 실패")).when(payouts).executeApproved(10L);

		assertThatCode(this::approve).doesNotThrowAnyException();

		InOrder order = inOrder(review, payouts);

		order.verify(review).approve(1L, "10", "최종 승인", UPDATED_AT, 20L, 30L, 28_460L, "v1");

		order.verify(payouts).executeApproved(10L);
	}

	private void approve() {
		service.approve(1L, "10", "최종 승인", UPDATED_AT, 20L, 30L, 28_460L, "v1");
	}
}