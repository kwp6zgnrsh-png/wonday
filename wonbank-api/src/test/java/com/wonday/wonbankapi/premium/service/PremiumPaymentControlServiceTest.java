package com.wonday.wonbankapi.premium.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.entity.PremiumPaymentControl;
import com.wonday.wonbankapi.premium.repository.PremiumPaymentControlRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 출금 시도 제어 서비스 단위 테스트")
class PremiumPaymentControlServiceTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0);

	private static final String OLD_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String NEW_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final PremiumPaymentRequest REQUEST = new PremiumPaymentRequest(42L, 1L, "7", OLD_GRANT, 11_600L,
		1L);

	@Mock
	private PremiumPaymentControlRepository controls;

	@Mock
	private EntityManager entityManager;

	private PremiumPaymentControlService service;

	@BeforeEach
	void setUp() {
		Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));

		service = new PremiumPaymentControlService(controls, entityManager, clock);
	}

	@Test
	@DisplayName("제어 행이 없으면 최초 시도로 생성하고 동의를 연결한다")
	void createsAndBindsFirstAttempt() {
		when(controls.findForUpdateByContractIdAndInstallmentNumber(42L, 1L)).thenReturn(Optional.empty());

		when(controls.saveAndFlush(any(PremiumPaymentControl.class))).thenAnswer(
			invocation -> invocation.getArgument(0));

		service.bindForPayment(REQUEST);

		org.mockito.ArgumentCaptor<PremiumPaymentControl> saved = org.mockito.ArgumentCaptor.forClass(
			PremiumPaymentControl.class);

		verify(controls).saveAndFlush(saved.capture());

		PremiumPaymentControl control = saved.getValue();

		assertThat(control.getContractId()).isEqualTo(42L);
		assertThat(control.getInstallmentNumber()).isEqualTo(1L);
		assertThat(control.getExternalMemberId()).isEqualTo("7");
		assertThat(control.getAmount()).isEqualTo(11_600L);
		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);

		verify(controls).flush();
		verifyNoInteractions(entityManager);
	}

	@Test
	@DisplayName("기존 제어 행은 잠금 조회와 갱신 후 동의를 연결한다")
	void refreshesExistingControlBeforeBinding() {
		PremiumPaymentControl control = control();

		givenExisting(control);

		service.bindForPayment(REQUEST);

		InOrder order = inOrder(controls, entityManager);

		order.verify(controls).findForUpdateByContractIdAndInstallmentNumber(42L, 1L);

		order.verify(entityManager).refresh(control, LockModeType.PESSIMISTIC_WRITE);

		order.verify(controls).flush();

		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);

		verify(controls, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 시도 번호가 변경됐으면 이전 요청을 거절한다")
	void rejectsAttemptChangedDuringRefresh() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW);

		givenExisting(control);

		doAnswer(invocation -> {
			control.blockAttemptAndAdvance(1L, "7", 11_600L, OLD_GRANT, NOW);

			return null;
		}).when(entityManager).refresh(control, LockModeType.PESSIMISTIC_WRITE);

		assertConflict(() -> service.bindForPayment(REQUEST));

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isNull();

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("차단된 이전 시도는 현재 동의를 덮어쓰지 못한다")
	void rejectsBlockedAttempt() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW);
		control.blockAttemptAndAdvance(1L, "7", 11_600L, OLD_GRANT, NOW);
		control.bindAttempt(2L, "7", 11_600L, NEW_GRANT, NOW);

		givenExisting(control);

		assertConflict(() -> service.bindForPayment(REQUEST));

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("원뱅킹이 허용한 다음 시도에는 새 동의를 연결한다")
	void bindsAllowedNextAttempt() {
		PremiumPaymentControl control = control();

		control.blockAttemptAndAdvance(1L, "7", 11_600L, OLD_GRANT, NOW);

		givenExisting(control);

		PremiumPaymentRequest nextRequest = new PremiumPaymentRequest(42L, 1L, "7", NEW_GRANT, 11_600L, 2L);

		service.bindForPayment(nextRequest);

		assertThat(control.getAttemptNumber()).isEqualTo(2L);
		assertThat(control.getGrantRef()).isEqualTo(NEW_GRANT);

		verify(controls).flush();
	}

	@Test
	@DisplayName("같은 시도에서 동의를 바꾸면 충돌로 거절한다")
	void rejectsChangedGrantWithinSameAttempt() {
		PremiumPaymentControl control = control();

		control.bindAttempt(1L, "7", 11_600L, OLD_GRANT, NOW);

		givenExisting(control);

		PremiumPaymentRequest changed = new PremiumPaymentRequest(42L, 1L, "7", NEW_GRANT, 11_600L, 1L);

		assertConflict(() -> service.bindForPayment(changed));

		assertThat(control.getGrantRef()).isEqualTo(OLD_GRANT);

		verify(controls, never()).flush();
	}

	@ParameterizedTest
	@CsvSource({"8, 11600", "7, 11601"})
	@DisplayName("기존 회원 또는 금액과 다르면 제어 행을 변경하지 않는다")
	void rejectsChangedOwnerOrAmount(String memberId, long amount) {
		PremiumPaymentControl control = control();

		givenExisting(control);

		PremiumPaymentRequest changed = new PremiumPaymentRequest(42L, 1L, memberId, OLD_GRANT, amount, 1L);

		assertConflict(() -> service.bindForPayment(changed));

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();

		verify(controls, never()).flush();
	}

	@Test
	@DisplayName("최초 행 생성이 경합으로 실패하면 오류를 전달하고 처리를 계속하지 않는다")
	void propagatesCreationConflict() {
		when(controls.findForUpdateByContractIdAndInstallmentNumber(42L, 1L)).thenReturn(Optional.empty());

		DataIntegrityViolationException failure = new DataIntegrityViolationException("합성 최초 생성 경합");

		when(controls.saveAndFlush(any(PremiumPaymentControl.class))).thenThrow(failure);

		assertThatThrownBy(() -> service.bindForPayment(REQUEST)).isSameAs(failure);

		verify(controls, never()).flush();
		verifyNoInteractions(entityManager);
	}

	@Test
	@DisplayName("잠금 조회만 수행하면 기존 동의와 시도 번호를 변경하지 않는다")
	void lockingDoesNotBindOrAdvanceAttempt() {
		PremiumPaymentControl control = control();

		givenExisting(control);

		assertThat(service.lock(REQUEST)).isSameAs(control);

		assertThat(control.getAttemptNumber()).isEqualTo(1L);
		assertThat(control.getGrantRef()).isNull();

		verify(controls, never()).flush();
		verify(controls, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("요청이 없으면 저장소를 호출하지 않는다")
	void rejectsNullRequest() {
		assertThatNullPointerException().isThrownBy(() -> service.bindForPayment(null));

		verifyNoInteractions(controls, entityManager);
	}

	private PremiumPaymentControl control() {
		return PremiumPaymentControl.create(42L, 1L, "7", 11_600L, NOW);
	}

	private void givenExisting(PremiumPaymentControl control) {
		when(controls.findForUpdateByContractIdAndInstallmentNumber(42L, 1L)).thenReturn(Optional.of(control));
	}

	private void assertConflict(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));
	}
}