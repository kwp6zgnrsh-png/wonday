package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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

import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;

import jakarta.persistence.LockModeType;

@DisplayName("1원 인증 확인 저장소의 완료 재조회와 회원 연결 단위 테스트")
class WonbankOneWonConfirmStoreTest extends OneWonStoreTestSupport {

	private WonbankOneWonConfirmStore store() {
		return new WonbankOneWonConfirmStore(verifications, memberLinks, entityManager, CLOCK);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("대기 인증의 확인 키를 정규화하고 실패 횟수 변경 없이 은행 확인 계획을 만든다")
	void preparesConfirmation(String role) {
		when(roleQuery.getSingleResult()).thenReturn(role);
		WonbankOneWonVerification row = pending();
		find(row);
		WonbankOneWonConfirmStore.Plan plan = store().prepare(MEMBER, REQUEST.toUpperCase(), CONFIRMATION.toUpperCase(), "123456");
		assertThat(plan.requestKey()).isEqualTo("one-won-confirm:" + REQUEST + ":" + CONFIRMATION);
		assertThat(plan.request().externalMemberId()).isEqualTo("5");
		assertThat(plan.request().code()).isEqualTo("123456");
		assertThat(plan.verificationRef()).isEqualTo(VERIFICATION);
		assertThat(plan.cachedResponse()).isNull();
		assertThat(row.getStatus()).isEqualTo(Status.PENDING);
		verify(entityManager).refresh(row, LockModeType.PESSIMISTIC_WRITE);
		verifyNoInteractions(memberLinks);
	}

	@Test
	@DisplayName("이미 완료한 인증은 재확인할 때 은행 호출용 계획 대신 기존 성공 결과를 돌려준다")
	void replaysVerifiedResult() {
		WonbankOneWonVerification row = pending();
		row.recordVerified(confirmedResponse(), NOW);
		find(row);
		WonbankOneWonConfirmStore.Plan plan = store().prepare(MEMBER, REQUEST, CONFIRMATION, "123456");
		WonbankOneWonConfirmResponse saved = java.util.Objects.requireNonNull(plan.cachedResponse());
		assertThat(saved.linkId()).isEqualTo(7L);
		assertThat(saved.accountRef()).isEqualTo(ACCOUNT);
		assertThat(saved.verifiedAt().toInstant()).isEqualTo(confirmedResponse().verifiedAt().toInstant());
		assertThat(saved.verifiedAt().getOffset().getTotalSeconds()).isEqualTo(9 * 3600);
	}

	@ParameterizedTest
	@CsvSource({"EXPIRED,EXPIRED", "LOCKED,LOCKED"})
	@DisplayName("만료와 입력 횟수 초과는 서로 다른 종료 사유로 반환한다")
	void reportsTerminalState(Status status, Reason reason) {
		WonbankOneWonVerification row = pending();
		ReflectionTestUtils.setField(row, "status", status);
		find(row);
		assertThatThrownBy(() -> store().prepare(MEMBER, REQUEST, CONFIRMATION, "123456"))
			.isInstanceOfSatisfying(WonbankOneWonException.class, error -> {
				assertThat(error.getReason()).isEqualTo(reason);
				assertThat(error.getRemainingAttempts()).isEqualTo(0);
			});
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"STARTING", "REJECTED"})
	@DisplayName("시작 결과가 없거나 거절된 인증은 확인 요청을 만들지 않는다")
	void refusesUnstartedVerification(Status status) {
		WonbankOneWonVerification row = starting();
		if (status == Status.REJECTED) row.recordStartRejected(NOW);
		find(row);
		assertStatus(() -> store().prepare(MEMBER, REQUEST, CONFIRMATION, "123456"), 409);
	}

	@Test
	@DisplayName("인증 완료 정보를 반영하고 새 회원 연결에 은행 연결 ID와 계좌를 저장한다")
	void createsMemberLink() {
		WonbankOneWonVerification row = pending();
		find(row);
		WonbankOneWonConfirmResponse response = store().recordVerified(MEMBER, REQUEST, confirmedResponse());
		assertThat(row.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT);
		ArgumentCaptor<WonbankMemberLink> saved = ArgumentCaptor.forClass(WonbankMemberLink.class);
		verify(memberLinks).save(saved.capture());
		assertThat(saved.getValue().getMemberId()).isEqualTo(MEMBER);
		assertThat(saved.getValue().getWonbankLinkId()).isEqualTo(7L);
		assertThat(saved.getValue().getVerifiedAccountRef()).isEqualTo(ACCOUNT);
		verify(memberLinks).flush();
		verify(verifications).flush();
	}

	@Test
	@DisplayName("기존 회원 연결이 있으면 새 행 대신 재인증 계좌와 시각을 갱신한다")
	void refreshesExistingMemberLink() {
		WonbankOneWonVerification row = pending();
		find(row);
		WonbankMemberLink link = WonbankMemberLink.create(MEMBER, new WonbankOneWonConfirmResponse(VERIFICATION,
			"VERIFIED", 7L, REQUEST, confirmedResponse().verifiedAt().minusSeconds(5)));
		when(memberLinks.findLockedByMemberId(MEMBER)).thenReturn(Optional.of(link));
		store().recordVerified(MEMBER, REQUEST, confirmedResponse());
		assertThat(link.getVerifiedAccountRef()).isEqualTo(ACCOUNT);
		assertThat(link.getLastVerifiedAt()).isEqualTo(NOW.minusSeconds(5));
		verify(entityManager).refresh(link, LockModeType.PESSIMISTIC_WRITE);
		verify(memberLinks, never()).save(any());
	}

	@Test
	@DisplayName("회원 연결 flush 실패를 숨기지 않고 호출자에게 전달한다")
	void propagatesLinkPersistenceFailure() {
		find(pending());
		IllegalStateException failure = new IllegalStateException("synthetic-storage-failure");
		doThrow(failure).when(memberLinks).flush();
		assertThatThrownBy(() -> store().recordVerified(MEMBER, REQUEST, confirmedResponse())).isSameAs(failure);
		verify(verifications, never()).flush();
	}

	@ParameterizedTest
	@EnumSource(value = Reason.class, names = {"EXPIRED", "LOCKED"})
	@DisplayName("은행이 확정한 종료 사유를 대기 인증에만 저장한다")
	void recordsTerminalFailure(Reason reason) {
		WonbankOneWonVerification row = pending();
		find(row);
		store().recordTerminalFailure(MEMBER, REQUEST, reason);
		assertThat(row.getStatus()).isEqualTo(reason == Reason.EXPIRED ? Status.EXPIRED : Status.LOCKED);
		verify(verifications).flush();
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"VERIFIED", "EXPIRED", "LOCKED", "REJECTED", "STARTING"})
	@DisplayName("늦게 도착한 만료 오류는 이미 성공하거나 종료한 인증을 되돌리지 않는다")
	void ignoresLateFailure(Status status) {
		WonbankOneWonVerification row = starting();
		ReflectionTestUtils.setField(row, "status", status);
		find(row);
		store().recordTerminalFailure(MEMBER, REQUEST, Reason.EXPIRED);
		assertThat(row.getStatus()).isEqualTo(status);
		verify(verifications, never()).flush();
	}

	@Test
	@DisplayName("통신 장애는 인증 종료 사유로 저장하지 않는다")
	void refusesNonterminalFailure() {
		assertThatThrownBy(() -> store().recordTerminalFailure(MEMBER, REQUEST, Reason.UNAVAILABLE))
			.isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(verifications, memberLinks);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"invalid", "1-1-1-1-1"})
	@DisplayName("잘못된 요청·확인 참조값은 회원 잠금 이전에 거절한다")
	void refusesMalformedReferences(String reference) {
		assertThatThrownBy(() -> store().prepare(MEMBER, reference, CONFIRMATION, "123456"))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> store().prepare(MEMBER, REQUEST, reference, "123456"))
			.isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(verifications, memberLinks);
	}

	@Test
	@DisplayName("없는 회원·허용되지 않은 역할·없는 본인 요청을 각각 구분한다")
	void refusesUnauthorizedMember() {
		when(memberQuery.getResultList()).thenReturn(List.of());
		assertStatus(() -> store().recordVerified(MEMBER, REQUEST, confirmedResponse()), 401);
		when(memberQuery.getResultList()).thenReturn(List.of(new Object()));
		when(roleQuery.getSingleResult()).thenReturn("ADMIN");
		assertStatus(() -> store().recordVerified(MEMBER, REQUEST, confirmedResponse()), 403);
		when(roleQuery.getSingleResult()).thenReturn("WORKER");
		assertStatus(() -> store().recordVerified(MEMBER, REQUEST, confirmedResponse()), 404);
		assertThatThrownBy(() -> store().recordTerminalFailure(0L, REQUEST, Reason.EXPIRED))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, int status) {
		assertThatThrownBy(action).isInstanceOfSatisfying(ResponseStatusException.class,
			error -> assertThat(error.getStatusCode().value()).isEqualTo(status));
	}
}
