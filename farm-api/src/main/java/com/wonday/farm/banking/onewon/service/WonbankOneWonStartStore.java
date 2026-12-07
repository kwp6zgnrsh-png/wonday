package com.wonday.farm.banking.onewon.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestCrypto;
import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestFingerprint;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;
import com.wonday.farm.banking.onewon.repository.WonbankOneWonVerificationRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
class WonbankOneWonStartStore {

	private final WonbankOneWonVerificationRepository verifications;
	private final WonbankOneWonIdentityReader identities;
	private final WonbankOneWonRequestCrypto crypto;
	private final WonbankOneWonRequestFingerprint fingerprints;
	private final EntityManager entityManager;
	private final Clock clock;

	WonbankOneWonStartStore(WonbankOneWonVerificationRepository verifications, WonbankOneWonIdentityReader identities,
		WonbankOneWonRequestCrypto crypto, WonbankOneWonRequestFingerprint fingerprints, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.verifications = verifications;
		this.identities = identities;
		this.crypto = crypto;
		this.fingerprints = fingerprints;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Plan prepare(long memberId, String requestRef, String bankCode, String accountNumber) {
		String normalizedRef = canonicalUuid(requestRef);
		validateAccountInput(bankCode, accountNumber);

		lockMember(memberId);

		Optional<WonbankOneWonVerification> found = verifications.findLockedByMemberIdAndRequestRef(memberId,
			normalizedRef);

		if (found.isPresent()) {
			WonbankOneWonVerification existing = found.orElseThrow();

			entityManager.refresh(existing, LockModeType.PESSIMISTIC_WRITE);

			return restore(existing, bankCode, accountNumber);
		}

		if (verifications.findByMemberIdAndStatusIn(memberId, List.of(Status.STARTING, Status.PENDING)).isPresent()) {
			throw conflict("이미 진행 중인 인증이 있습니다. 기존 인증 요청으로 이어서 진행해 주세요.");
		}

		WonbankOneWonStartRequest request = identities.read(memberId, bankCode, accountNumber);

		String requestKey = "one-won-start:" + normalizedRef;

		WonbankOneWonVerification verification = WonbankOneWonVerification.create(memberId, normalizedRef, requestKey,
			fingerprints.fingerprint(request), nowUtc());

		verification.attachStartRequestSnapshot(crypto.encrypt(memberId, normalizedRef, request));

		verifications.saveAndFlush(verification);

		return new Plan(normalizedRef, requestKey, request, null);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public WonbankOneWonStartResponse recordStarted(long memberId, String requestRef,
		WonbankOneWonStartResponse response) {
		WonbankOneWonVerification verification = lockVerification(memberId, requestRef);

		verification.recordStarted(response, nowUtc());

		if (verification.getStatus() != Status.PENDING) {
			throw conflict("이미 종료된 인증입니다. 현재 회원 연결 상태를 확인해 주세요.");
		}

		verifications.flush();

		return savedResponse(verification);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void recordRejected(long memberId, String requestRef) {
		WonbankOneWonVerification verification = lockVerification(memberId, requestRef);

		// 다른 요청이 이미 시작 결과를 저장했다면 되돌리지 않는다.
		if (verification.getStatus() != Status.STARTING) {
			return;
		}

		verification.recordStartRejected(nowUtc());
		verifications.flush();
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Optional<RecoveryTarget> expiredPending(long memberId) {
		lockMember(memberId);
		Optional<WonbankOneWonVerification> found = verifications.findByMemberIdAndStatusIn(memberId, List.of(Status.PENDING));
		if (found.isEmpty()) return Optional.empty();
		WonbankOneWonVerification verification = found.orElseThrow();
		entityManager.refresh(verification, LockModeType.PESSIMISTIC_WRITE);
		if (verification.getStatus() != Status.PENDING || verification.getExpiresAt() == null
			|| nowUtc().isBefore(verification.getExpiresAt())) return Optional.empty();
		return Optional.of(new RecoveryTarget(verification.getRequestRef(),
			Objects.requireNonNull(verification.getVerificationRef()), verification.getExpiresAt()));
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void recordRecoveredTerminal(long memberId, RecoveryTarget target, WonbankOneWonRecoveryResponse response) {
		WonbankOneWonVerification verification = lockVerification(memberId, target.requestRef());
		if (!Objects.equals(verification.getVerificationRef(), response.verificationRef())
			|| !Objects.equals(verification.getExpiresAt(), response.expiresAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime())) {
			throw new IllegalArgumentException("기존 인증과 복구 결과가 다릅니다.");
		}
		if (verification.getStatus() != Status.PENDING) return;
		switch (response.status()) {
			case EXPIRED -> verification.recordExpired(nowUtc());
			case LOCKED -> verification.recordLocked(nowUtc());
			case CANCELLED -> verification.recordCancelled(nowUtc());
			default -> throw new IllegalArgumentException("확정된 종료 상태만 반영할 수 있습니다.");
		}
		verifications.flush();
	}

	/* kwp6zgnrsh */
	record RecoveryTarget(String requestRef, String verificationRef, LocalDateTime expiresAt) {
		@Override
		public String toString() { return "OneWonRecoveryTarget[REDACTED]"; }
	}

	private Plan restore(WonbankOneWonVerification verification, String bankCode, String accountNumber) {
		if (verification.getStatus() != Status.STARTING && verification.getStatus() != Status.PENDING) {

			throw conflict("종료된 인증 요청입니다. 새 요청 참조값을 사용해 주세요.");
		}

		String ciphertext = verification.getStartRequestCiphertext();

		if (ciphertext == null) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "기존 인증 요청의 복구 정보를 확인할 수 없습니다.");
		}

		WonbankOneWonStartRequest request = crypto.decrypt(verification.getMemberId(), verification.getRequestRef(),
			ciphertext);

		if (!fingerprints.matches(verification.getStartRequestHmac(), request)) {
			throw new IllegalStateException("저장된 인증 요청과 검증값이 일치하지 않습니다.");
		}

		if (!request.bankCode().equals(bankCode) || !request.accountNumber()
			.replace("-", "")
			.equals(accountNumber.replace("-", ""))) {

			throw conflict("같은 요청 참조값으로 은행이나 계좌번호를 변경할 수 없습니다.");
		}

		WonbankOneWonStartResponse cached =
			verification.getStatus() == Status.PENDING ? savedResponse(verification) : null;

		return new Plan(verification.getRequestRef(), verification.getStartRequestKey(), request, cached);
	}

	private WonbankOneWonVerification lockVerification(long memberId, String requestRef) {
		String normalizedRef = canonicalUuid(requestRef);

		lockMember(memberId);

		WonbankOneWonVerification verification = verifications.findLockedByMemberIdAndRequestRef(memberId,
				normalizedRef)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "본인의 인증 요청을 찾을 수 없습니다."));

		entityManager.refresh(verification, LockModeType.PESSIMISTIC_WRITE);

		return verification;
	}

	private void lockMember(long memberId) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID가 필요합니다.");
		}

		List<Object> members = entityManager.createQuery("""
				select member
				from Member member
				where member.id = :memberId
				""", Object.class)
			.setParameter("memberId", memberId)
			.setLockMode(LockModeType.PESSIMISTIC_WRITE)
			.getResultList();

		if (members.size() != 1) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인한 회원을 확인할 수 없습니다.");
		}

		String role = entityManager.createQuery("""
			select member.role
			from Member member
			where member.id = :memberId
			""", String.class).setParameter("memberId", memberId).getSingleResult();

		if (!"WORKER".equals(role) && !"EMPLOYER".equals(role)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 인증을 진행할 수 있습니다.");
		}
	}

	private WonbankOneWonStartResponse savedResponse(WonbankOneWonVerification verification) {
		return new WonbankOneWonStartResponse(Objects.requireNonNull(verification.getVerificationRef()), "PENDING",
			Objects.requireNonNull(verification.getVerificationCreatedAt())
				.atOffset(ZoneOffset.UTC)
				.withOffsetSameInstant(ZoneOffset.ofHours(9)), Objects.requireNonNull(verification.getExpiresAt())
			.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}

	private static void validateAccountInput(String bankCode, String accountNumber) {
		if (bankCode == null || !bankCode.matches("[0-9]{3}") || accountNumber == null || !accountNumber.matches(
			"(?:[0-9]{13}|[0-9]{4}-[0-9]{3}-[0-9]{6})")) {

			throw new IllegalArgumentException("은행 코드와 계좌번호를 확인해 주세요.");
		}
	}

	private static String canonicalUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("요청 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("요청 참조값이 올바르지 않습니다.");
		}

		return normalized;
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private static ResponseStatusException conflict(String message) {
		return new ResponseStatusException(HttpStatus.CONFLICT, message);
	}

	/* kwp6zgnrsh */
	record Plan(String requestRef, String requestKey, WonbankOneWonStartRequest request,
				@Nullable WonbankOneWonStartResponse cachedResponse) {
		@Override
		public String toString() {
			return "WonbankOneWonStartPlan[REDACTED]";
		}
	}
}