package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;

import jakarta.persistence.LockModeType;

@DisplayName("1원 인증 시작 저장소의 요청 고정과 만료 복구 단위 테스트")
class WonbankOneWonStartStoreTest extends OneWonStoreTestSupport {

	private WonbankOneWonStartStore store(Clock clock) {
		return new WonbankOneWonStartStore(verifications, identities, crypto, fingerprints, entityManager, clock);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("회원 잠금 후 최초 요청과 암호화 스냅샷을 저장하고 아직 은행 성공으로 표시하지 않는다")
	void preparesFreshSnapshot(String role) {
		when(roleQuery.getSingleResult()).thenReturn(role);
		when(identities.read(MEMBER, "020", "1002-123-456789")).thenReturn(input());
		WonbankOneWonStartStore.Plan plan = store(CLOCK).prepare(MEMBER, REQUEST.toUpperCase(), "020", "1002-123-456789");
		assertThat(plan.requestRef()).isEqualTo(REQUEST);
		assertThat(plan.requestKey()).isEqualTo("one-won-start:" + REQUEST);
		assertThat(plan.request()).isEqualTo(input());
		assertThat(plan.cachedResponse()).isNull();
		ArgumentCaptor<WonbankOneWonVerification> saved = ArgumentCaptor.forClass(WonbankOneWonVerification.class);
		verify(verifications).saveAndFlush(saved.capture());
		WonbankOneWonVerification row = saved.getValue();
		assertThat(row.getStatus()).isEqualTo(Status.STARTING);
		assertThat(row.getCreatedAt()).isEqualTo(NOW);
		assertThat(fingerprints.matches(row.getStartRequestHmac(), input())).isTrue();
		assertThat(crypto.decrypt(MEMBER, REQUEST, row.getStartRequestCiphertext())).isEqualTo(input());
		assertThat(row.getStartRequestCiphertext()).doesNotContain(input().identityNumber(), input().phone());
		verify(memberQuery).setLockMode(LockModeType.PESSIMISTIC_WRITE);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"STARTING", "PENDING"})
	@DisplayName("재시도는 변경된 회원 정보를 읽지 않고 최초 요청·키와 기존 시작 결과를 복원한다")
	void restoresOriginalSnapshot(Status status) {
		WonbankOneWonVerification row = status == Status.STARTING ? starting() : pending();
		find(row);
		WonbankOneWonStartStore.Plan plan = store(CLOCK).prepare(MEMBER, REQUEST, "020", "1002123456789");
		assertThat(plan.request()).isEqualTo(input());
		assertThat(plan.requestKey()).isEqualTo(row.getStartRequestKey());
		assertThat(plan.cachedResponse() != null).isEqualTo(status == Status.PENDING);
		if (plan.cachedResponse() != null) {
			assertThat(plan.cachedResponse().verificationRef()).isEqualTo(VERIFICATION);
			assertThat(plan.cachedResponse().expiresAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		}
		verifyNoInteractions(identities);
		verify(verifications, never()).saveAndFlush(any());
		verify(entityManager).refresh(row, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("다른 활성 인증이 있으면 새 요청이나 암호화 저장을 만들지 않는다")
	void refusesSecondActiveRequest() {
		when(verifications.findByMemberIdAndStatusIn(eq(MEMBER), anyList())).thenReturn(Optional.of(pending()));
		assertStatus(() -> store(CLOCK).prepare(MEMBER, REQUEST, "020", "1002123456789"), 409);
		verifyNoInteractions(identities);
		verify(verifications, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@CsvSource({"021,1002123456789", "020,1002123456788"})
	@DisplayName("같은 요청 키에서 은행 또는 계좌번호를 변경하면 충돌한다")
	void refusesChangedAccount(String bank, String number) {
		find(pending());
		assertStatus(() -> store(CLOCK).prepare(MEMBER, REQUEST, bank, number), 409);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"VERIFIED", "EXPIRED", "LOCKED", "REJECTED"})
	@DisplayName("종료된 요청 참조값을 다시 사용해 새 인증을 시작하지 않는다")
	void refusesClosedRequest(Status status) {
		WonbankOneWonVerification row = pending();
		ReflectionTestUtils.setField(row, "status", status);
		find(row);
		assertStatus(() -> store(CLOCK).prepare(MEMBER, REQUEST, "020", "1002123456789"), 409);
	}

	@Test
	@DisplayName("저장된 스냅샷이 없으면 현재 회원 정보로 대체하지 않고 복구 불가로 거절한다")
	void refusesMissingSnapshot() {
		WonbankOneWonVerification row = starting();
		ReflectionTestUtils.setField(row, "startRequestCiphertext", null);
		find(row);
		assertStatus(() -> store(CLOCK).prepare(MEMBER, REQUEST, "020", "1002123456789"), 503);
		verifyNoInteractions(identities);
	}

	@Test
	@DisplayName("스냅샷 검증값이 다르면 추가 입금 요청을 만들지 않는다")
	void refusesCorruptedFingerprint() {
		WonbankOneWonVerification row = starting();
		ReflectionTestUtils.setField(row, "startRequestHmac", "0".repeat(64));
		find(row);
		assertThatThrownBy(() -> store(CLOCK).prepare(MEMBER, REQUEST, "020", "1002123456789"))
			.isInstanceOf(IllegalStateException.class);
		verify(verifications, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("시작 성공을 저장하고 이미 완료된 인증에 늦게 온 시작 응답은 거절한다")
	void storesStartedResponse() {
		WonbankOneWonVerification row = starting();
		find(row);
		WonbankOneWonStartResponse saved = store(CLOCK).recordStarted(MEMBER, REQUEST, startResponse());
		assertThat(saved.verificationRef()).isEqualTo(VERIFICATION);
		assertThat(saved.createdAt().toInstant()).isEqualTo(startResponse().createdAt().toInstant());
		assertThat(row.getStatus()).isEqualTo(Status.PENDING);
		verify(verifications).flush();
		row.recordVerified(confirmedResponse(), NOW);
		assertStatus(() -> store(CLOCK).recordStarted(MEMBER, REQUEST, startResponse()), 409);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"STARTING", "PENDING"})
	@DisplayName("시작 거절은 STARTING만 종료하고 저장된 시작 성공을 되돌리지 않는다")
	void recordsRejectionOnlyBeforeStart(Status status) {
		WonbankOneWonVerification row = status == Status.STARTING ? starting() : pending();
		find(row);
		store(CLOCK).recordRejected(MEMBER, REQUEST);
		assertThat(row.getStatus()).isEqualTo(status == Status.STARTING ? Status.REJECTED : Status.PENDING);
		if (status == Status.STARTING) verify(verifications).flush();
		else verify(verifications, never()).flush();
	}

	@Test
	@DisplayName("활성 인증이 없거나 잠금 갱신 후 종료됐으면 만료 복구 대상을 반환하지 않는다")
	void skipsAbsentOrRefreshedTerminal() {
		assertThat(store(CLOCK).expiredPending(MEMBER)).isEmpty();
		WonbankOneWonVerification row = pending();
		when(verifications.findByMemberIdAndStatusIn(eq(MEMBER), anyList())).thenReturn(Optional.of(row));
		doAnswer(invocation -> { row.recordExpired(NOW); return null; }).when(entityManager)
			.refresh(row, LockModeType.PESSIMISTIC_WRITE);
		assertThat(store(CLOCK).expiredPending(MEMBER)).isEmpty();
	}

	@Test
	@DisplayName("만료 직전은 복구하지 않고 만료 시각과 같으면 은행 확인 대상을 반환한다")
	void observesExpiryBoundary() {
		WonbankOneWonVerification row = pending();
		when(verifications.findByMemberIdAndStatusIn(eq(MEMBER), anyList())).thenReturn(Optional.of(row));
		Clock before = Clock.fixed(row.getExpiresAt().minusNanos(1000).toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
		Clock exact = Clock.fixed(row.getExpiresAt().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
		assertThat(store(before).expiredPending(MEMBER)).isEmpty();
		WonbankOneWonStartStore.RecoveryTarget target = store(exact).expiredPending(MEMBER).orElseThrow();
		assertThat(target.verificationRef()).isEqualTo(VERIFICATION);
		assertThat(target.requestRef()).isEqualTo(REQUEST);
	}

	@ParameterizedTest
	@CsvSource({"EXPIRED,EXPIRED", "LOCKED,LOCKED", "CANCELLED,REJECTED"})
	@DisplayName("은행이 확정한 만료·잠금·취소만 로컬 종료 상태에 반영한다")
	void recordsTerminalRecovery(WonbankOneWonRecoveryResponse.Status remote, Status local) {
		WonbankOneWonVerification row = pending();
		find(row);
		WonbankOneWonStartStore.RecoveryTarget target = new WonbankOneWonStartStore.RecoveryTarget(REQUEST,
			VERIFICATION, row.getExpiresAt());
		store(CLOCK).recordRecoveredTerminal(MEMBER, target, new WonbankOneWonRecoveryResponse(VERIFICATION,
			remote, startResponse().expiresAt(), null));
		assertThat(row.getStatus()).isEqualTo(local);
		verify(verifications).flush();
	}

	@Test
	@DisplayName("복구 응답의 인증 대상·만료 시각이 다르거나 상태가 미확정이면 저장하지 않는다")
	void refusesMismatchedRecovery() {
		WonbankOneWonVerification row = pending();
		find(row);
		WonbankOneWonStartStore.RecoveryTarget target = new WonbankOneWonStartStore.RecoveryTarget(REQUEST,
			VERIFICATION, row.getExpiresAt());
		for (WonbankOneWonRecoveryResponse response : List.of(
			new WonbankOneWonRecoveryResponse(ACCOUNT, WonbankOneWonRecoveryResponse.Status.EXPIRED, startResponse().expiresAt(), null),
			new WonbankOneWonRecoveryResponse(VERIFICATION, WonbankOneWonRecoveryResponse.Status.EXPIRED, startResponse().expiresAt().plusSeconds(1), null),
			new WonbankOneWonRecoveryResponse(VERIFICATION, WonbankOneWonRecoveryResponse.Status.PENDING, startResponse().expiresAt(), null))) {
			assertThatThrownBy(() -> store(CLOCK).recordRecoveredTerminal(MEMBER, target, response))
				.isInstanceOf(IllegalArgumentException.class);
		}
		verify(verifications, never()).flush();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"bad", "1-1-1-1-1"})
	@DisplayName("요청 참조 형식이 잘못되면 회원과 인증 저장소를 읽지 않는다")
	void rejectsInvalidReference(String reference) {
		assertThatThrownBy(() -> store(CLOCK).prepare(MEMBER, reference, "020", "1002123456789"))
			.isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(verifications, identities);
	}

	@ParameterizedTest
	@CsvSource({"02,1002123456789", "020,123", "020,1002--123-456789"})
	@DisplayName("은행·계좌 형식 오류는 잠금을 얻기 전에 거절한다")
	void rejectsInvalidAccount(String bank, String number) {
		assertThatThrownBy(() -> store(CLOCK).prepare(MEMBER, REQUEST, bank, number)).isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(verifications, identities);
	}

	@Test
	@DisplayName("양수가 아닌 회원·없는 회원·지원하지 않는 역할은 잠금 단계에서 차단한다")
	void checksMemberBeforeRepository() {
		assertThatThrownBy(() -> store(CLOCK).expiredPending(0L)).isInstanceOf(IllegalArgumentException.class);
		when(memberQuery.getResultList()).thenReturn(List.of());
		assertStatus(() -> store(CLOCK).expiredPending(MEMBER), 401);
		when(memberQuery.getResultList()).thenReturn(List.of(new Object()));
		when(roleQuery.getSingleResult()).thenReturn("ADMIN");
		assertStatus(() -> store(CLOCK).expiredPending(MEMBER), 403);
		verifyNoInteractions(verifications);
	}

	@Test
	@DisplayName("자신의 요청이 없으면 시작 결과 저장을 404로 거절한다")
	void refusesMissingVerification() {
		assertStatus(() -> store(CLOCK).recordStarted(MEMBER, REQUEST, startResponse()), 404);
		verify(verifications, never()).flush();
	}

	private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, int status) {
		assertThatThrownBy(action).isInstanceOfSatisfying(ResponseStatusException.class,
			error -> assertThat(error.getStatusCode().value()).isEqualTo(status));
	}
}
