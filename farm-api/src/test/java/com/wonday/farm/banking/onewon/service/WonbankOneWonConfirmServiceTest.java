package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.banking.onewon.service.WonbankOneWonConfirmStore.Plan;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("농업 원뱅킹 1원 인증 확인 서비스 단위 테스트")
class WonbankOneWonConfirmServiceTest {

	private static final String REQUEST_REF = "11111111-1111-4111-8111-111111111111";

	private static final String VERIFICATION_REF = "22222222-2222-4222-8222-222222222222";

	private static final String CONFIRMATION_REF = "33333333-3333-4333-8333-333333333333";

	private static final String ACCOUNT_REF = "44444444-4444-4444-8444-444444444444";

	private static final String REQUEST_KEY = "one-won-confirm:" + REQUEST_REF + ":" + CONFIRMATION_REF;

	@Mock
	private WonbankOneWonConfirmStore store;

	@Mock
	private WonbankOneWonClient client;

	private WonbankOneWonConfirmService service;

	@BeforeEach
	void setUp() {
		service = new WonbankOneWonConfirmService(store, client);
	}

	@Test
	@DisplayName("확인 준비·원뱅킹 호출·완료 저장 순서로 실행한다")
	void confirmsAndStoresResult() {
		Plan plan = stubPlan(null);
		WonbankOneWonConfirmResponse response = response();

		when(client.confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY)).thenReturn(response);

		when(store.recordVerified(42L, REQUEST_REF, response)).thenReturn(response);

		assertThat(confirm()).isEqualTo(response);

		InOrder order = inOrder(store, client);

		order.verify(store).prepare(42L, REQUEST_REF, CONFIRMATION_REF, "001234");
		order.verify(client).confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY);
		order.verify(store).recordVerified(42L, REQUEST_REF, response);
	}

	@Test
	@DisplayName("완료 결과가 이미 저장됐으면 원뱅킹을 다시 호출하지 않는다")
	void returnsCachedResult() {
		WonbankOneWonConfirmResponse response = response();
		stubPlan(response);

		assertThat(confirm()).isEqualTo(response);

		verifyNoInteractions(client);
		verify(store, never()).recordVerified(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("인증번호 불일치는 종료 상태를 저장하지 않고 반환한다")
	void preservesPendingAfterMismatch() {
		Plan plan = stubPlan(null);

		WonbankOneWonException failure = new WonbankOneWonException(Reason.INVALID_CODE, 3);

		when(client.confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY)).thenThrow(failure);

		assertThatThrownBy(this::confirm).isSameAs(failure);

		verify(store, never()).recordTerminalFailure(anyLong(), anyString(), any());
		verify(store, never()).recordVerified(anyLong(), anyString(), any());
	}

	@ParameterizedTest
	@EnumSource(value = Reason.class, names = {"EXPIRED", "LOCKED"})
	@DisplayName("만료와 입력 횟수 초과는 종료 상태를 저장한 뒤 반환한다")
	void storesTerminalFailure(Reason reason) {
		Plan plan = stubPlan(null);

		WonbankOneWonException failure = new WonbankOneWonException(reason, 0);

		when(client.confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY)).thenThrow(failure);

		assertThatThrownBy(this::confirm).isSameAs(failure);

		verify(store).recordTerminalFailure(42L, REQUEST_REF, reason);
		verify(store, never()).recordVerified(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("통신 시간 초과는 완료나 종료 상태로 저장하지 않는다")
	void preservesPendingAfterTimeout() {
		Plan plan = stubPlan(null);

		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(client.confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY)).thenThrow(timeout);

		assertThatThrownBy(this::confirm).isSameAs(timeout);

		verify(store, never()).recordTerminalFailure(anyLong(), anyString(), any());
		verify(store, never()).recordVerified(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("농업 DB 저장 실패를 원뱅킹 인증 실패로 바꾸지 않는다")
	void propagatesDatabaseFailure() {
		Plan plan = stubPlan(null);
		WonbankOneWonConfirmResponse response = response();

		RuntimeException failure = new IllegalStateException("테스트용 완료 저장 실패");

		when(client.confirm(VERIFICATION_REF, plan.request(), REQUEST_KEY)).thenReturn(response);

		when(store.recordVerified(42L, REQUEST_REF, response)).thenThrow(failure);

		assertThatThrownBy(this::confirm).isSameAs(failure);

		verify(store, never()).recordTerminalFailure(anyLong(), anyString(), any());
	}

	private WonbankOneWonConfirmResponse confirm() {
		return service.confirm(42L, REQUEST_REF, CONFIRMATION_REF, "001234");
	}

	private Plan stubPlan(@Nullable WonbankOneWonConfirmResponse cached) {
		Plan plan = new Plan(REQUEST_REF, VERIFICATION_REF, REQUEST_KEY,
			new WonbankOneWonConfirmRequest("42", "001234"), cached);

		when(store.prepare(42L, REQUEST_REF, CONFIRMATION_REF, "001234")).thenReturn(plan);

		return plan;
	}

	private WonbankOneWonConfirmResponse response() {
		return new WonbankOneWonConfirmResponse(VERIFICATION_REF, "VERIFIED", 7L, ACCOUNT_REF,
			OffsetDateTime.parse("2026-12-07T12:01:00+09:00"));
	}
}