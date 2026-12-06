package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankPremiumPaymentRequest;
import com.wonday.insurance.banklink.WonbankAccountLinkException;
import com.wonday.insurance.premium.PremiumPaymentPlan.Execute;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 처리 후보 실행기 단위 테스트")
class PremiumPaymentCandidateProcessorTest {

	private static final PremiumPaymentCandidate CANDIDATE = new PremiumPaymentCandidate(7L, 42L, 1);

	@Mock
	private PremiumPaymentPreparationService preparations;

	@Mock
	private PremiumPaymentService payments;

	@Mock
	private PremiumPaymentStartRetryStore retries;

	private PremiumPaymentCandidateProcessor processor;

	@BeforeEach
	void setUp() {
		processor = new PremiumPaymentCandidateProcessor(preparations, payments, retries);
	}

	@Test
	@DisplayName("선점에 성공하면 준비가 끝난 계획을 실행한다")
	void executesPreparedPlan() {
		Execute plan = plan();

		when(preparations.prepareAutomatic(CANDIDATE)).thenReturn(Optional.of(plan));

		processor.payAutomatically(CANDIDATE);

		InOrder order = inOrder(preparations, payments);

		order.verify(preparations).prepareAutomatic(CANDIDATE);
		order.verify(payments).executePrepared(plan);

		verifyNoInteractions(retries);
		verifyNoMoreInteractions(preparations, payments);
	}

	@Test
	@DisplayName("선점 대상이 없어지면 원뱅킹 실행과 재시도 예약을 하지 않는다")
	void skipsEmptyPreparation() {
		when(preparations.prepareAutomatic(CANDIDATE)).thenReturn(Optional.empty());

		processor.payAutomatically(CANDIDATE);

		verify(preparations).prepareAutomatic(CANDIDATE);
		verifyNoInteractions(payments, retries);
	}

	@Test
	@DisplayName("준비 중 계좌 동의 오류가 나면 해당 코드로 신규 출금 재시도를 예약한다")
	void schedulesRetryForAccountPreparationFailure() {
		WonbankAccountLinkException failure = new WonbankAccountLinkException(HttpStatus.CONFLICT,
			"WONBANK_ACCOUNT_GRANT_EXPIRED", "계좌 동의가 만료되었습니다.");

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		processor.payAutomatically(CANDIDATE);

		InOrder order = inOrder(preparations, retries);

		order.verify(preparations).prepareAutomatic(CANDIDATE);
		order.verify(retries).schedule(CANDIDATE, "WONBANK_ACCOUNT_GRANT_EXPIRED");

		verifyNoInteractions(payments);
		verifyNoMoreInteractions(retries);
	}

	@Test
	@DisplayName("준비 중 청구 상태 충돌은 신규 출금 재시도로 예약한다")
	void schedulesRetryForBillingConflict() {
		PremiumBillingException failure = new PremiumBillingException(HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_NOT_ALLOWED", "납부를 시작할 수 없는 계약입니다.");

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		processor.payAutomatically(CANDIDATE);

		verify(retries).schedule(CANDIDATE, "PREMIUM_PAYMENT_NOT_ALLOWED");

		verifyNoInteractions(payments);
		verifyNoMoreInteractions(retries);
	}

	@ParameterizedTest
	@ValueSource(ints = {400, 404, 503})
	@DisplayName("준비 중 발생한 충돌 이외의 청구 오류는 재시도로 숨기지 않는다")
	void propagatesNonConflictBillingFailure(int status) {
		PremiumBillingException failure = new PremiumBillingException(HttpStatus.valueOf(status),
			"PREMIUM_PREPARATION_ERROR", "합성 준비 오류입니다.");

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(failure);

		verifyNoInteractions(payments, retries);
	}

	@ParameterizedTest
	@ValueSource(ints = {401, 403})
	@DisplayName("후보 조회 후 회원 권한이 바뀌면 신규 출금 재시도를 예약한다")
	void schedulesRetryForChangedMemberAuthorization(int status) {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.valueOf(status));

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		processor.payAutomatically(CANDIDATE);

		verify(retries).schedule(CANDIDATE, "PREMIUM_AUTO_PAYMENT_MEMBER_NOT_AUTHORIZED");

		verifyNoInteractions(payments);
		verifyNoMoreInteractions(retries);
	}

	@Test
	@DisplayName("준비 중 예상하지 못한 HTTP 오류는 재시도로 숨기지 않는다")
	void propagatesUnexpectedResponseStatus() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(failure);

		verifyNoInteractions(payments, retries);
	}

	@Test
	@DisplayName("준비 중 DB 장애가 나면 출금 실행과 재시도 예약을 하지 않는다")
	void propagatesPreparationDatabaseFailure() {
		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 DB 장애");

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(failure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(failure);

		verifyNoInteractions(payments, retries);
	}

	@Test
	@DisplayName("출금 실행 단계의 계좌 오류를 신규 출금 재시도로 처리하지 않는다")
	void doesNotScheduleStartRetryAfterExecutionFailure() {
		Execute plan = plan();

		WonbankAccountLinkException failure = new WonbankAccountLinkException(HttpStatus.CONFLICT,
			"WONBANK_ACCOUNT_GRANT_EXPIRED", "합성 실행 단계 오류입니다.");

		when(preparations.prepareAutomatic(CANDIDATE)).thenReturn(Optional.of(plan));

		when(payments.executePrepared(plan)).thenThrow(failure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(failure);

		verify(payments).executePrepared(plan);
		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("출금 실행 후 로컬 저장 오류도 신규 출금 예약으로 처리하지 않는다")
	void propagatesExecutionDatabaseFailureWithoutStartRetry() {
		Execute plan = plan();

		DataAccessResourceFailureException failure = new DataAccessResourceFailureException("합성 결과 저장 실패");

		when(preparations.prepareAutomatic(CANDIDATE)).thenReturn(Optional.of(plan));

		when(payments.executePrepared(plan)).thenThrow(failure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(failure);

		verifyNoInteractions(retries);
	}

	@Test
	@DisplayName("재시도 저장 중 발생한 DB 장애를 숨기지 않는다")
	void propagatesRetryStoreFailure() {
		WonbankAccountLinkException preparationFailure = new WonbankAccountLinkException(HttpStatus.CONFLICT,
			"WONBANK_PREMIUM_ACCOUNT_REQUIRED", "출금 계좌가 필요합니다.");

		DataAccessResourceFailureException storeFailure = new DataAccessResourceFailureException("합성 예약 저장 실패");

		when(preparations.prepareAutomatic(CANDIDATE)).thenThrow(preparationFailure);

		when(retries.schedule(CANDIDATE, "WONBANK_PREMIUM_ACCOUNT_REQUIRED")).thenThrow(storeFailure);

		assertThatThrownBy(() -> processor.payAutomatically(CANDIDATE)).isSameAs(storeFailure);

		verifyNoInteractions(payments);
	}

	@Test
	@DisplayName("결과 확인은 기존 거래 확인 서비스에 위임한다")
	void delegatesConfirmation() {
		processor.confirm(CANDIDATE);

		verify(payments).confirm(CANDIDATE);
		verifyNoMoreInteractions(payments);
		verifyNoInteractions(preparations, retries);
	}

	@Test
	@DisplayName("결과 확인 중 발생한 오류는 신규 출금 재시도로 처리하지 않는다")
	void doesNotScheduleStartRetryForConfirmationFailure() {
		PremiumBillingException failure = new PremiumBillingException(HttpStatus.CONFLICT,
			"PREMIUM_PAYMENT_RESULT_CONFLICT", "기존 수납 결과와 다릅니다.");

		when(payments.confirm(CANDIDATE)).thenThrow(failure);

		assertThatThrownBy(() -> processor.confirm(CANDIDATE)).isSameAs(failure);

		verifyNoInteractions(preparations, retries);
	}

	private Execute plan() {
		WonbankPremiumPaymentRequest request = new WonbankPremiumPaymentRequest(42L, 1L, "7",
			"33333333-3333-4333-8333-333333333333", 11_600L);

		return new Execute(7L, 100L, "66666666-6666-4666-8666-666666666666", false, request,
			"22222222-2222-4222-8222-222222222222");
	}
}