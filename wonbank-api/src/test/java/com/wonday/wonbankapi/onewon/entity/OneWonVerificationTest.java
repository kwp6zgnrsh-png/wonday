package com.wonday.wonbankapi.onewon.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.CodeCheckResult;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("1원 인증 상태 관리")
class OneWonVerificationTest {

	private static final String VERIFICATION_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	// 암호화 계산을 수행하지 않는 엔티티 테스트용 합성 검증값이다.
	private static final String CORRECT_HMAC = "a".repeat(64);
	private static final String WRONG_HMAC = "b".repeat(64);

	private static final Long LINK_ID = 200L;
	private static final int MAX_ATTEMPTS = 5;

	private static final LocalDateTime CREATED_AT = TestFixtures.nowUtc();
	private static final LocalDateTime NOW = CREATED_AT.plusMinutes(1);
	private static final LocalDateTime EXPIRES_AT = CREATED_AT.plusMinutes(5);

	@Test
	@DisplayName("인증은 실패 횟수 0의 대기 상태로 생성된다")
	void startsPending() {
		OneWonVerification verification = newVerification();

		assertThat(verification.getVerificationRef()).isEqualTo(VERIFICATION_REF);
		assertThat(verification.getRequestId()).isEqualTo(1L);
		assertThat(verification.getClientService()).isEqualTo(ClientService.FARM);
		assertThat(verification.getExternalMemberId()).isEqualTo("42");
		assertThat(verification.getCustomerId()).isEqualTo(10L);
		assertThat(verification.getAccountId()).isEqualTo(100L);
		assertThat(verification.getTransactionId()).isEqualTo(1000L);
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getFailedAttempts()).isZero();
		assertThat(verification.getMaxAttempts()).isEqualTo(MAX_ATTEMPTS);
		assertThat(verification.getLinkId()).isNull();
		assertThat(verification.getVerifiedAt()).isNull();
	}

	@Test
	@DisplayName("올바른 검증값은 일치 결과를 반환하지만 연결 완료 상태로 바꾸지 않는다")
	void matchesCodeWithoutCompleting() {
		OneWonVerification verification = newVerification();

		CodeCheckResult result = verification.checkCode(CORRECT_HMAC, NOW);

		assertThat(result).isEqualTo(CodeCheckResult.MATCHED);
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getFailedAttempts()).isZero();
		assertThat(verification.getLinkId()).isNull();
		assertThat(verification.getVerifiedAt()).isNull();
	}

	@Test
	@DisplayName("잘못된 번호는 실패 횟수를 증가시킨다")
	void incrementsFailedAttempts() {
		OneWonVerification verification = newVerification();

		CodeCheckResult result = verification.checkCode(WRONG_HMAC, NOW);

		assertThat(result).isEqualTo(CodeCheckResult.MISMATCH);
		assertThat(verification.getFailedAttempts()).isEqualTo(1);
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
	}

	@Test
	@DisplayName("최대 실패 횟수에 도달하면 잠기고 이후 시도 횟수는 증가하지 않는다")
	void locksAtMaximumAttempts() {
		OneWonVerification verification = newVerification();

		for (int attempt = 1; attempt < MAX_ATTEMPTS; attempt++) {
			assertThat(verification.checkCode(WRONG_HMAC, NOW)).isEqualTo(CodeCheckResult.MISMATCH);
			assertThat(verification.getFailedAttempts()).isEqualTo(attempt);
		}

		assertThat(verification.checkCode(WRONG_HMAC, NOW)).isEqualTo(CodeCheckResult.LOCKED);
		assertThat(verification.getStatus()).isEqualTo(Status.LOCKED);
		assertThat(verification.getFailedAttempts()).isEqualTo(MAX_ATTEMPTS);

		assertThat(verification.checkCode(CORRECT_HMAC, NOW)).isEqualTo(CodeCheckResult.LOCKED);
		assertThat(verification.checkCode(WRONG_HMAC, NOW)).isEqualTo(CodeCheckResult.LOCKED);
		assertThat(verification.getFailedAttempts()).isEqualTo(MAX_ATTEMPTS);
	}

	@Test
	@DisplayName("실패 후 올바른 번호를 입력해도 기존 실패 횟수는 유지한다")
	void preservesFailureCountAfterMatch() {
		OneWonVerification verification = newVerification();
		verification.checkCode(WRONG_HMAC, NOW);

		assertThat(verification.checkCode(CORRECT_HMAC, NOW)).isEqualTo(CodeCheckResult.MATCHED);
		assertThat(verification.getFailedAttempts()).isEqualTo(1);
	}

	@Test
	@DisplayName("만료 직전에는 인증번호를 확인할 수 있다")
	void acceptsCodeBeforeExpiry() {
		OneWonVerification verification = newVerification();

		CodeCheckResult result = verification.checkCode(CORRECT_HMAC, EXPIRES_AT.minusNanos(1000));

		assertThat(result).isEqualTo(CodeCheckResult.MATCHED);
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
	}

	@Test
	@DisplayName("만료 시각부터는 올바른 번호도 거부하고 만료 상태로 변경한다")
	void expiresAtDeadline() {
		OneWonVerification verification = newVerification();

		CodeCheckResult result = verification.checkCode(CORRECT_HMAC, EXPIRES_AT);

		assertThat(result).isEqualTo(CodeCheckResult.EXPIRED);
		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);
		assertThat(verification.getFailedAttempts()).isZero();
	}

	@Test
	@DisplayName("만료된 요청의 잘못된 번호는 실패 횟수를 증가시키지 않는다")
	void doesNotCountFailureAfterExpiry() {
		OneWonVerification verification = newVerification();

		assertThat(verification.checkCode(WRONG_HMAC, EXPIRES_AT.plusSeconds(1))).isEqualTo(CodeCheckResult.EXPIRED);

		assertThat(verification.getFailedAttempts()).isZero();
	}

	@Test
	@DisplayName("올바른 검증값과 회원 연결로 인증을 완료한다")
	void completesVerification() {
		OneWonVerification verification = newVerification();

		assertThat(verification.checkCode(CORRECT_HMAC, NOW)).isEqualTo(CodeCheckResult.MATCHED);

		verification.verify(CORRECT_HMAC, LINK_ID, NOW);

		assertThat(verification.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(verification.getLinkId()).isEqualTo(LINK_ID);
		assertThat(verification.getVerifiedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("검증값이 다르면 인증 완료를 직접 호출해도 성공하지 않는다")
	void rejectsCompletionWithWrongCode() {
		OneWonVerification verification = newVerification();

		assertThatThrownBy(() -> verification.verify(WRONG_HMAC, LINK_ID, NOW)).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getLinkId()).isNull();
		assertThat(verification.getVerifiedAt()).isNull();
	}

	@Test
	@DisplayName("만료 시각에는 인증 완료 처리를 할 수 없다")
	void rejectsCompletionAtExpiry() {
		OneWonVerification verification = newVerification();

		assertThatThrownBy(() -> verification.verify(CORRECT_HMAC, LINK_ID, EXPIRES_AT)).isInstanceOf(
			IllegalStateException.class);

		assertThat(verification.getLinkId()).isNull();
		assertThat(verification.getVerifiedAt()).isNull();
	}

	@Test
	@DisplayName("유효하지 않은 회원 연결 ID로 인증을 완료할 수 없다")
	void rejectsInvalidLinkId() {
		for (Long linkId : new Long[] {null, 0L, -1L}) {
			OneWonVerification verification = newVerification();

			assertThatThrownBy(() -> verification.verify(CORRECT_HMAC, linkId, NOW)).isInstanceOf(
				IllegalArgumentException.class);

			assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
			assertThat(verification.getLinkId()).isNull();
			assertThat(verification.getVerifiedAt()).isNull();
		}
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"VERIFIED", "LOCKED", "EXPIRED", "CANCELLED"})
	@DisplayName("종료된 인증은 결과를 유지하고 다시 완료하거나 취소할 수 없다")
	void preservesTerminalState(Status terminalStatus) {
		OneWonVerification verification = newVerification();

		switch (terminalStatus) {
			case VERIFIED -> verification.verify(CORRECT_HMAC, LINK_ID, NOW);
			case LOCKED -> {
				for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
					verification.checkCode(WRONG_HMAC, NOW);
				}
			}
			case EXPIRED -> verification.expireIfNecessary(EXPIRES_AT);
			case CANCELLED -> verification.cancel(NOW);
			default -> throw new IllegalArgumentException("잘못된 테스트 상태");
		}

		int originalAttempts = verification.getFailedAttempts();
		Long originalLinkId = verification.getLinkId();
		LocalDateTime originalVerifiedAt = verification.getVerifiedAt();

		CodeCheckResult expected = switch (terminalStatus) {
			case VERIFIED -> CodeCheckResult.ALREADY_VERIFIED;
			case LOCKED -> CodeCheckResult.LOCKED;
			case EXPIRED -> CodeCheckResult.EXPIRED;
			case CANCELLED -> CodeCheckResult.CANCELLED;
			default -> throw new IllegalArgumentException("잘못된 테스트 상태");
		};

		assertThat(verification.checkCode(CORRECT_HMAC, EXPIRES_AT)).isEqualTo(expected);

		verification.cancel(EXPIRES_AT);

		assertThat(verification.expireIfNecessary(EXPIRES_AT)).isFalse();

		assertThatThrownBy(() -> verification.verify(CORRECT_HMAC, LINK_ID, EXPIRES_AT)).isInstanceOf(
			IllegalStateException.class);

		assertThat(verification.getStatus()).isEqualTo(terminalStatus);
		assertThat(verification.getFailedAttempts()).isEqualTo(originalAttempts);
		assertThat(verification.getLinkId()).isEqualTo(originalLinkId);
		assertThat(verification.getVerifiedAt()).isEqualTo(originalVerifiedAt);
	}

	@Test
	@DisplayName("만료 처리는 기한이 지난 대기 요청에 한 번만 적용된다")
	void expiresPendingRequestOnce() {
		OneWonVerification verification = newVerification();

		assertThat(verification.expireIfNecessary(NOW)).isFalse();
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);

		assertThat(verification.expireIfNecessary(EXPIRES_AT)).isTrue();
		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);

		assertThat(verification.expireIfNecessary(EXPIRES_AT)).isFalse();
	}

	@Test
	@DisplayName("유효기간 내 대기 요청을 취소하면 취소 상태가 된다")
	void cancelsPendingRequest() {
		OneWonVerification verification = newVerification();

		verification.cancel(NOW);

		assertThat(verification.getStatus()).isEqualTo(Status.CANCELLED);
		assertThat(verification.getLinkId()).isNull();
		assertThat(verification.getVerifiedAt()).isNull();
	}

	@Test
	@DisplayName("이미 기한이 지난 대기 요청은 취소 대신 만료로 처리한다")
	void expiresInsteadOfCancellingAfterDeadline() {
		OneWonVerification verification = newVerification();

		verification.cancel(EXPIRES_AT);

		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);
	}

	@Test
	@DisplayName("생성 시각보다 이른 시각의 처리를 거부한다")
	void rejectsTimeBeforeCreation() {
		OneWonVerification verification = newVerification();
		LocalDateTime earlier = CREATED_AT.minusSeconds(1);

		assertThatThrownBy(() -> verification.checkCode(CORRECT_HMAC, earlier)).isInstanceOf(
			IllegalArgumentException.class);
		assertThatThrownBy(() -> verification.verify(CORRECT_HMAC, LINK_ID, earlier)).isInstanceOf(
			IllegalArgumentException.class);
		assertThatThrownBy(() -> verification.expireIfNecessary(earlier)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> verification.cancel(earlier)).isInstanceOf(IllegalArgumentException.class);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getFailedAttempts()).isZero();
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1})
	@DisplayName("최대 실패 횟수는 양수여야 한다")
	void rejectsInvalidMaximumAttempts(int maxAttempts) {
		assertThatThrownBy(() -> createVerification(maxAttempts, CREATED_AT, EXPIRES_AT)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("만료 시각은 생성 시각보다 늦어야 한다")
	void rejectsInvalidExpiry() {
		assertThatThrownBy(() -> createVerification(MAX_ATTEMPTS, CREATED_AT, CREATED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertThatThrownBy(() -> createVerification(MAX_ATTEMPTS, CREATED_AT, CREATED_AT.minusSeconds(1))).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("생성·만료·인증 완료 시각을 마이크로초 정밀도로 저장한다")
	void truncatesTimestamps() {
		OneWonVerification verification = createVerification(MAX_ATTEMPTS, CREATED_AT.plusNanos(789),
			EXPIRES_AT.plusNanos(789));

		verification.verify(CORRECT_HMAC, LINK_ID, NOW.plusNanos(789));

		assertThat(verification.getCreatedAt()).isEqualTo(CREATED_AT);
		assertThat(verification.getExpiresAt()).isEqualTo(EXPIRES_AT);
		assertThat(verification.getVerifiedAt()).isEqualTo(NOW);
	}

	private OneWonVerification newVerification() {
		return createVerification(MAX_ATTEMPTS, CREATED_AT, EXPIRES_AT);
	}

	private OneWonVerification createVerification(int maxAttempts, LocalDateTime createdAt, LocalDateTime expiresAt) {
		return new OneWonVerification(VERIFICATION_REF, 1L, ClientService.FARM, "42", 10L, 100L, 1000L, CORRECT_HMAC,
			maxAttempts, createdAt, expiresAt);
	}
}