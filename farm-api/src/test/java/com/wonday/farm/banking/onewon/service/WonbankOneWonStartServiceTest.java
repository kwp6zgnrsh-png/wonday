package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.jspecify.annotations.Nullable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartStore.Plan;
import com.wonday.farm.member.identity.NationalityType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("농업 원뱅킹 1원 인증 시작 서비스 단위 테스트")
class WonbankOneWonStartServiceTest {

	private static final long MEMBER_ID = 42L;

	private static final String REQUEST_REF = "11111111-1111-4111-8111-111111111111";

	private static final String VERIFICATION_REF = "22222222-2222-4222-8222-222222222222";

	private static final String REQUEST_KEY = "one-won-start:" + REQUEST_REF;

	private static final String BANK_CODE = "020";
	private static final String ACCOUNT_NUMBER = "1002123456789";

	@Mock
	private WonbankOneWonStartStore store;

	@Mock
	private WonbankOneWonClient client;

	@Mock
	private WonbankOneWonRecoveryService recoveries;

	private WonbankOneWonStartService service;

	@BeforeEach
	void setUp() {
		service = new WonbankOneWonStartService(store, client, recoveries);
	}

	@Test
	@DisplayName("준비된 최초 요청과 키로 호출한 뒤 시작 결과를 저장한다")
	void preparesCallsAndStoresResult() {
		Plan plan = stubPlan(null);
		WonbankOneWonStartResponse response = response();

		when(client.start(plan.request(), REQUEST_KEY)).thenReturn(response);

		when(store.recordStarted(MEMBER_ID, REQUEST_REF, response)).thenReturn(response);

		WonbankOneWonStartResponse result = start();

		assertThat(result).isEqualTo(response);

		InOrder order = inOrder(store, client);

		order.verify(store).prepare(MEMBER_ID, REQUEST_REF, BANK_CODE, ACCOUNT_NUMBER);
		order.verify(client).start(plan.request(), REQUEST_KEY);
		order.verify(store).recordStarted(MEMBER_ID, REQUEST_REF, response);
	}

	@Test
	@DisplayName("이미 저장된 시작 결과가 있으면 원뱅킹을 다시 호출하지 않는다")
	void returnsCachedResponse() {
		WonbankOneWonStartResponse response = response();

		stubPlan(response);

		assertThat(start()).isEqualTo(response);

		verifyNoInteractions(client);

		verify(store, never()).recordStarted(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("시간 초과는 거절 상태로 바꾸지 않고 그대로 전달한다")
	void preservesRequestAfterTimeout() {
		Plan plan = stubPlan(null);

		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		when(client.start(plan.request(), REQUEST_KEY)).thenThrow(timeout);

		assertThatThrownBy(this::start).isSameAs(timeout);

		verify(store, never()).recordRejected(anyLong(), anyString());
		verify(store, never()).recordStarted(anyLong(), anyString(), any());
	}

	@ParameterizedTest
	@EnumSource(value = Reason.class, names = {"INVALID_REQUEST", "NOT_AUTHORIZED", "NOT_FOUND"})
	@DisplayName("시작 요청의 확정적 거절은 거절 상태를 저장한다")
	void storesDefinitiveRejection(Reason reason) {
		Plan plan = stubPlan(null);

		WonbankOneWonException failure = new WonbankOneWonException(reason);

		when(client.start(plan.request(), REQUEST_KEY)).thenThrow(failure);

		assertThatThrownBy(this::start).isSameAs(failure);

		verify(store).recordRejected(MEMBER_ID, REQUEST_REF);
		verify(store, never()).recordStarted(anyLong(), anyString(), any());
	}

	@ParameterizedTest
	@EnumSource(value = Reason.class, names = {"AUTHENTICATION_FAILED", "CONFLICT", "UNAVAILABLE"})
	@DisplayName("서버 인증 문제·충돌·장애는 최초 요청을 유지한다")
	void preservesRequestForUnresolvedFailure(Reason reason) {
		Plan plan = stubPlan(null);

		WonbankOneWonException failure = new WonbankOneWonException(reason);

		when(client.start(plan.request(), REQUEST_KEY)).thenThrow(failure);

		assertThatThrownBy(this::start).isSameAs(failure);

		verify(store, never()).recordRejected(anyLong(), anyString());
		verify(store, never()).recordStarted(anyLong(), anyString(), any());
	}

	@Test
	@DisplayName("시작 결과 DB 저장 실패를 원뱅킹 거절로 바꾸지 않는다")
	void propagatesResultStoreFailure() {
		Plan plan = stubPlan(null);
		WonbankOneWonStartResponse response = response();

		RuntimeException databaseFailure = new IllegalStateException("테스트용 결과 저장 실패");

		when(client.start(plan.request(), REQUEST_KEY)).thenReturn(response);

		when(store.recordStarted(MEMBER_ID, REQUEST_REF, response)).thenThrow(databaseFailure);

		assertThatThrownBy(this::start).isSameAs(databaseFailure);

		verify(store, never()).recordRejected(anyLong(), anyString());
	}

	private WonbankOneWonStartResponse start() {
		return service.start(MEMBER_ID, REQUEST_REF, BANK_CODE, ACCOUNT_NUMBER);
	}

	private Plan stubPlan(@Nullable WonbankOneWonStartResponse cachedResponse) {
		WonbankOneWonStartRequest request =
			new WonbankOneWonStartRequest(
				"42",
				"테스트 회원",
				NationalityType.DOMESTIC,
				"01012345678",
				"0000000000000",
				BANK_CODE,
				ACCOUNT_NUMBER
			);

		Plan plan = new Plan(
			REQUEST_REF,
			REQUEST_KEY,
			request,
			cachedResponse
		);

		when(store.prepare(
			MEMBER_ID, REQUEST_REF, BANK_CODE, ACCOUNT_NUMBER
		)).thenReturn(plan);

		return plan;
	}

	private WonbankOneWonStartResponse response() {
		return new WonbankOneWonStartResponse(VERIFICATION_REF, "PENDING",
			OffsetDateTime.parse("2026-12-07T12:00:00+09:00"), OffsetDateTime.parse("2026-12-07T12:10:00+09:00"));
	}
}