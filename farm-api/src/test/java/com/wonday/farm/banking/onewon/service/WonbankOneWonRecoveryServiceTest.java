package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse.Status;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartStore.RecoveryTarget;

/* kwp6zgnrsh */
@DisplayName("농업 1원 인증 만료·응답 유실 복구 서비스 단위 테스트")
class WonbankOneWonRecoveryServiceTest {
	private static final String REQUEST = "11111111-1111-4111-8111-111111111111";
	private static final String VERIFICATION = "22222222-2222-4222-8222-222222222222";
	private static final LocalDateTime EXPIRES = LocalDateTime.of(2026, 12, 7, 3, 10);
	private final WonbankOneWonStartStore starts = mock(WonbankOneWonStartStore.class);
	private final WonbankOneWonConfirmStore confirmations = mock(WonbankOneWonConfirmStore.class);
	private final WonbankOneWonClient client = mock(WonbankOneWonClient.class);
	private final WonbankOneWonRecoveryService service = new WonbankOneWonRecoveryService(starts, confirmations, client);
	private final RecoveryTarget target = new RecoveryTarget(REQUEST, VERIFICATION, EXPIRES);

	@Test
	@DisplayName("만료된 대기 인증이 없으면 원뱅킹을 호출하지 않는다")
	void skipsWithoutExpiredPending() {
		when(starts.expiredPending(42L)).thenReturn(Optional.empty());
		assertThat(service.recoverExpired(42L)).isFalse();
		verifyNoInteractions(client, confirmations);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"EXPIRED", "LOCKED", "CANCELLED"})
	@DisplayName("원뱅킹에서 확정한 종료 상태만 기존 요청에 반영한다")
	void storesConfirmedTerminalState(Status status) {
		prepare();
		WonbankOneWonRecoveryResponse response = new WonbankOneWonRecoveryResponse(
			VERIFICATION, status, EXPIRES.atOffset(ZoneOffset.UTC), null);
		when(client.recover(VERIFICATION, 42L)).thenReturn(response);
		assertThat(service.recoverExpired(42L)).isFalse();
		verify(starts).recordRecoveredTerminal(42L, target, response);
		verifyNoInteractions(confirmations);
	}

	@Test
	@DisplayName("은행의 성공 결과를 회원 연결과 함께 반영하고 새 인증 시작을 중단하도록 알린다")
	void recoversSuccess() {
		prepare();
		WonbankOneWonConfirmResponse confirmation = new WonbankOneWonConfirmResponse(VERIFICATION, "VERIFIED", 7L,
			"33333333-3333-4333-8333-333333333333", EXPIRES.minusMinutes(1).atOffset(ZoneOffset.UTC));
		when(client.recover(VERIFICATION, 42L)).thenReturn(new WonbankOneWonRecoveryResponse(
			VERIFICATION, Status.VERIFIED, EXPIRES.atOffset(ZoneOffset.UTC), confirmation));
		assertThat(service.recoverExpired(42L)).isTrue();
		verify(confirmations).recordVerified(42L, REQUEST, confirmation);
		verify(starts, never()).recordRecoveredTerminal(anyLong(), any(), any());
	}

	@Test
	@DisplayName("은행이 아직 대기 중이면 로컬 시각만으로 만료시키지 않는다")
	void preservesPendingFromBank() {
		prepare();
		when(client.recover(VERIFICATION, 42L)).thenReturn(new WonbankOneWonRecoveryResponse(
			VERIFICATION, Status.PENDING, EXPIRES.atOffset(ZoneOffset.UTC), null));
		assertThat(service.recoverExpired(42L)).isFalse();
		verify(starts, never()).recordRecoveredTerminal(anyLong(), any(), any());
		verifyNoInteractions(confirmations);
	}

	@Test
	@DisplayName("은행 복구 타임아웃은 기존 인증을 종료하지 않는다")
	void preservesPendingOnTimeout() {
		prepare();
		when(client.recover(VERIFICATION, 42L)).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));
		assertThatThrownBy(() -> service.recoverExpired(42L)).isInstanceOf(WonbankCommunicationException.class);
		verify(starts, never()).recordRecoveredTerminal(anyLong(), any(), any());
		verifyNoInteractions(confirmations);
	}

	@Test
	@DisplayName("기존 인증과 만료 시각이 다른 응답은 반영하지 않는다")
	void rejectsMismatchedRecovery() {
		prepare();
		when(client.recover(VERIFICATION, 42L)).thenReturn(new WonbankOneWonRecoveryResponse(
			VERIFICATION, Status.EXPIRED, EXPIRES.plusMinutes(1).atOffset(ZoneOffset.UTC), null));
		assertThatThrownBy(() -> service.recoverExpired(42L)).isInstanceOf(WonbankCommunicationException.class);
		verify(starts, never()).recordRecoveredTerminal(anyLong(), any(), any());
		verifyNoInteractions(confirmations);
	}

	private void prepare() {
		when(starts.expiredPending(42L)).thenReturn(Optional.of(target));
	}
}
