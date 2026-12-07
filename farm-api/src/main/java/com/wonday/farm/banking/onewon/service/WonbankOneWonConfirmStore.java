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

import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException.Reason;
import com.wonday.farm.banking.onewon.repository.WonbankOneWonVerificationRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
@Service
class WonbankOneWonConfirmStore {

	private final WonbankOneWonVerificationRepository verifications;
	private final WonbankMemberLinkRepository memberLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	WonbankOneWonConfirmStore(WonbankOneWonVerificationRepository verifications,
		WonbankMemberLinkRepository memberLinks, EntityManager entityManager,
		@Qualifier("farmWonbankClock") Clock clock) {
		this.verifications = verifications;
		this.memberLinks = memberLinks;
		this.entityManager = entityManager;
		this.clock = clock;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Plan prepare(long memberId, String requestRef, String confirmationRef, String code) {
		String normalizedRequest = canonicalUuid(requestRef);
		String normalizedConfirmation = canonicalUuid(confirmationRef);

		WonbankOneWonConfirmRequest request = new WonbankOneWonConfirmRequest(Long.toString(memberId), code);

		WonbankOneWonVerification verification = lockVerification(memberId, normalizedRequest);

		String requestKey = "one-won-confirm:" + normalizedRequest + ":" + normalizedConfirmation;

		if (verification.getStatus() == Status.VERIFIED) {
			return new Plan(normalizedRequest, Objects.requireNonNull(verification.getVerificationRef()), requestKey,
				request, savedResponse(verification));
		}

		if (verification.getStatus() == Status.EXPIRED) {
			throw new WonbankOneWonException(Reason.EXPIRED, 0);
		}

		if (verification.getStatus() == Status.LOCKED) {
			throw new WonbankOneWonException(Reason.LOCKED, 0);
		}

		if (verification.getStatus() != Status.PENDING) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "인증 시작 결과를 확인한 뒤 인증번호를 입력해 주세요.");
		}

		return new Plan(normalizedRequest, Objects.requireNonNull(verification.getVerificationRef()), requestKey,
			request, null);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public WonbankOneWonConfirmResponse recordVerified(long memberId, String requestRef,
		WonbankOneWonConfirmResponse response) {
		Objects.requireNonNull(response, "인증 완료 결과가 필요합니다.");

		WonbankOneWonVerification verification = lockVerification(memberId, requestRef);

		verification.recordVerified(response, nowUtc());

		Optional<WonbankMemberLink> found = memberLinks.findLockedByMemberId(memberId);

		if (found.isPresent()) {
			WonbankMemberLink link = found.orElseThrow();

			entityManager.refresh(link, LockModeType.PESSIMISTIC_WRITE);

			link.recordReverified(response);
		} else {
			memberLinks.save(WonbankMemberLink.create(memberId, response));
		}

		// 두 테이블 모두 저장에 성공해야 함께 커밋된다.
		memberLinks.flush();
		verifications.flush();

		return savedResponse(verification);
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public void recordTerminalFailure(long memberId, String requestRef, Reason reason) {
		if (reason != Reason.EXPIRED && reason != Reason.LOCKED) {
			throw new IllegalArgumentException("만료 또는 입력 횟수 초과 결과만 저장할 수 있습니다.");
		}

		WonbankOneWonVerification verification = lockVerification(memberId, requestRef);

		// 완료됐거나 이미 종료된 인증을 늦은 오류로 변경하지 않는다.
		if (verification.getStatus() != Status.PENDING) {
			return;
		}

		if (reason == Reason.EXPIRED) {
			verification.recordExpired(nowUtc());
		} else {
			verification.recordLocked(nowUtc());
		}

		verifications.flush();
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

	private WonbankOneWonConfirmResponse savedResponse(WonbankOneWonVerification verification) {
		return new WonbankOneWonConfirmResponse(Objects.requireNonNull(verification.getVerificationRef()), "VERIFIED",
			Objects.requireNonNull(verification.getWonbankLinkId()).longValue(),
			Objects.requireNonNull(verification.getVerifiedAccountRef()),
			Objects.requireNonNull(verification.getVerifiedAt())
				.atOffset(ZoneOffset.UTC)
				.withOffsetSameInstant(ZoneOffset.ofHours(9)));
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

	/* kwp6zgnrsh */
	record Plan(String requestRef, String verificationRef, String requestKey, WonbankOneWonConfirmRequest request,
				@Nullable WonbankOneWonConfirmResponse cachedResponse) {
		@Override
		public String toString() {
			return "WonbankOneWonConfirmPlan[REDACTED]";
		}
	}
}