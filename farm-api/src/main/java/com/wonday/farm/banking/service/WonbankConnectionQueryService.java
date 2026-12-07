package com.wonday.farm.banking.service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.memberlink.dto.WonbankMemberLinkResponse;
import com.wonday.farm.banking.memberlink.entity.WonbankMemberLink;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.dto.OneWonCurrentVerificationResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification.Status;
import com.wonday.farm.banking.onewon.repository.WonbankOneWonVerificationRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankConnectionQueryService {

	private final WonbankOneWonVerificationRepository verifications;
	private final WonbankMemberLinkRepository memberLinks;
	private final EntityManager entityManager;

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public OneWonCurrentVerificationResponse findCurrentVerification(long memberId) {
		requireMember(memberId);

		Optional<WonbankOneWonVerification> found = verifications.findByMemberIdAndStatusIn(memberId,
			List.of(Status.STARTING, Status.PENDING));

		if (found.isEmpty()) {
			return OneWonCurrentVerificationResponse.none();
		}

		WonbankOneWonVerification verification = found.orElseThrow();

		entityManager.refresh(verification);

		// 조회 도중 다른 트랜잭션이 인증을 완료했을 수 있다.
		if (verification.getStatus() != Status.STARTING && verification.getStatus() != Status.PENDING) {

			return OneWonCurrentVerificationResponse.none();
		}

		LocalDateTime expiresAt = verification.getExpiresAt();

		return new OneWonCurrentVerificationResponse(true, verification.getRequestRef(), verification.getStatus(),
			verification.getVerificationRef(), korea(verification.getCreatedAt()),
			expiresAt == null ? null : korea(expiresAt));
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
	public WonbankMemberLinkResponse findMemberLink(long memberId) {
		requireMember(memberId);

		Optional<WonbankMemberLink> found = memberLinks.findByMemberId(memberId);

		if (found.isEmpty()) {
			return WonbankMemberLinkResponse.none();
		}

		WonbankMemberLink link = found.orElseThrow();

		entityManager.refresh(link);

		return new WonbankMemberLinkResponse(true, link.getWonbankLinkId(), link.getVerifiedAccountRef(),
			korea(link.getLinkedAt()), korea(link.getLastVerifiedAt()));
	}

	private void requireMember(long memberId) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID가 필요합니다.");
		}

		List<String> roles = entityManager.createQuery("""
			select member.role
			from Member member
			where member.id = :memberId
			""", String.class).setParameter("memberId", memberId).getResultList();

		if (roles.size() != 1) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인한 회원을 확인할 수 없습니다.");
		}

		String role = roles.getFirst();

		if (!"WORKER".equals(role) && !"EMPLOYER".equals(role)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 원뱅킹 연결을 조회할 수 있습니다.");
		}
	}

	private static OffsetDateTime korea(LocalDateTime value) {
		return Objects.requireNonNull(value).atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9));
	}
}