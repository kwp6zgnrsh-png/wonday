package com.wonday.farm.banking.onewon.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 1원 인증 엔티티 단위 테스트")
class WonbankOneWonVerificationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String REQUEST = "11111111-1111-4111-8111-111111111111";

	private static final String VERIFICATION = "22222222-2222-4222-8222-222222222222";

	private static final String ACCOUNT = "33333333-3333-4333-8333-333333333333";

	@Test
	@DisplayName("인증 요청은 시작 대기 상태와 최초 요청 정보를 저장한다")
	void createsStartingVerification() {
		WonbankOneWonVerification verification = create();

		assertThat(verification.getMemberId()).isEqualTo(42L);
		assertThat(verification.getRequestRef()).isEqualTo(REQUEST);
		assertThat(verification.getStartRequestKey()).isEqualTo("start-001");
		assertThat(verification.getStartRequestHmac()).isEqualTo("a".repeat(64));
		assertThat(verification.getStatus()).isEqualTo(Status.STARTING);
		assertThat(verification.getCreatedAt()).isEqualTo(NOW);
		assertThat(verification.getVerificationRef()).isNull();
	}

	@Test
	@DisplayName("시작 응답을 반복 저장해도 최초 인증 정보와 수정 시각을 유지한다")
	void keepsStartResultOnReplay() {
		WonbankOneWonVerification verification = create();

		verification.recordStarted(startResponse(), NOW.plusSeconds(1));

		verification.recordStarted(startResponse(), NOW.plusSeconds(2));

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getVerificationRef()).isEqualTo(VERIFICATION);
		assertThat(verification.getVerificationCreatedAt()).isEqualTo(NOW);
		assertThat(verification.getExpiresAt()).isEqualTo(NOW.plusMinutes(10));
		assertThat(verification.getUpdatedAt()).isEqualTo(NOW.plusSeconds(1));
	}

	@Test
	@DisplayName("인증 완료 응답을 반복 저장해도 기존 완료 결과를 유지한다")
	void keepsVerifiedResultOnReplay() {
		WonbankOneWonVerification verification = pending();

		verification.recordVerified(confirmResponse(), NOW.plusMinutes(1));

		verification.recordVerified(confirmResponse(), NOW.plusMinutes(2));

		assertThat(verification.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(verification.getWonbankLinkId()).isEqualTo(7L);
		assertThat(verification.getVerifiedAccountRef()).isEqualTo(ACCOUNT);
		assertThat(verification.getVerifiedAt()).isEqualTo(NOW.plusSeconds(30));
		assertThat(verification.getUpdatedAt()).isEqualTo(NOW.plusMinutes(1));

		// 지연된 시작 응답도 VERIFIED를 PENDING으로 되돌리지 않는다.
		verification.recordStarted(startResponse(), NOW.plusMinutes(3));

		assertThat(verification.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(verification.getUpdatedAt()).isEqualTo(NOW.plusMinutes(1));
	}

	@Test
	@DisplayName("다른 인증의 성공 응답은 현재 인증을 완료하지 못한다")
	void rejectsDifferentVerificationResult() {
		WonbankOneWonVerification verification = pending();

		WonbankOneWonConfirmResponse different = new WonbankOneWonConfirmResponse(REQUEST, "VERIFIED", 7L, ACCOUNT,
			NOW.plusSeconds(30).atOffset(ZoneOffset.UTC));

		assertThatThrownBy(() -> verification.recordVerified(different, NOW.plusMinutes(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getWonbankLinkId()).isNull();
	}

	@Test
	@DisplayName("만료가 확정된 인증은 대기나 완료 상태로 되돌리지 않는다")
	void preservesExpiredState() {
		WonbankOneWonVerification verification = pending();

		verification.recordExpired(NOW.plusMinutes(10));

		verification.recordStarted(startResponse(), NOW.plusMinutes(11));

		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);

		assertThatThrownBy(() -> verification.recordVerified(confirmResponse(), NOW.plusMinutes(11))).isInstanceOf(
			IllegalStateException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);
	}

	@Test
	@DisplayName("입력 횟수 초과는 잠금 상태로 기록하고 반복 응답은 상태를 유지한다")
	void recordsLockedState() {
		WonbankOneWonVerification verification = pending();

		verification.recordLocked(NOW.plusMinutes(1));
		verification.recordLocked(NOW.plusMinutes(2));

		assertThat(verification.getStatus()).isEqualTo(Status.LOCKED);
		assertThat(verification.getUpdatedAt()).isEqualTo(NOW.plusMinutes(1));
	}

	@Test
	@DisplayName("이미 시작된 인증은 시작 요청 거절 상태로 변경할 수 없다")
	void rejectsStartRejectionAfterPending() {
		WonbankOneWonVerification verification = pending();

		assertThatThrownBy(() -> verification.recordStartRejected(NOW.plusSeconds(2))).isInstanceOf(
			IllegalStateException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
	}

	@Test
	@DisplayName("유효기간 종료 시각과 같은 인증 완료 시각은 거절한다")
	void rejectsCompletionAtExpiration() {
		WonbankOneWonVerification verification = pending();

		WonbankOneWonConfirmResponse expired = new WonbankOneWonConfirmResponse(VERIFICATION, "VERIFIED", 7L, ACCOUNT,
			NOW.plusMinutes(10).atOffset(ZoneOffset.UTC));

		assertThatThrownBy(() -> verification.recordVerified(expired, NOW.plusMinutes(11))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
	}

	private WonbankOneWonVerification create() {
		return WonbankOneWonVerification.create(42L, REQUEST, "start-001", "a".repeat(64), NOW);
	}

	private WonbankOneWonVerification pending() {
		WonbankOneWonVerification verification = create();

		verification.recordStarted(startResponse(), NOW.plusSeconds(1));

		return verification;
	}

	private WonbankOneWonStartResponse startResponse() {
		return new WonbankOneWonStartResponse(VERIFICATION, "PENDING", NOW.atOffset(ZoneOffset.UTC),
			NOW.plusMinutes(10).atOffset(ZoneOffset.UTC));
	}

	private WonbankOneWonConfirmResponse confirmResponse() {
		return new WonbankOneWonConfirmResponse(VERIFICATION, "VERIFIED", 7L, ACCOUNT,
			NOW.plusSeconds(30).atOffset(ZoneOffset.UTC));
	}
}