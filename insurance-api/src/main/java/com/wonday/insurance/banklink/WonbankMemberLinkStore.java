package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankMemberLinkStore {

	private final MemberAccessService members;
	private final WonbankMemberIdentityReader identityReader;
	private final WonbankMemberLinkRepository links;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public WonbankMemberLink confirm(long memberId, WonbankMemberLinkRequest sentRequest,
		WonbankMemberLinkResponse response) {
		Objects.requireNonNull(sentRequest, "원뱅킹으로 전송한 연결 요청이 필요합니다.");

		Objects.requireNonNull(response, "원뱅킹 회원 연결 응답이 필요합니다.");

		// 최초 연결에는 연결 행이 없으므로 회원 행부터 잠근다.
		// 외부 호출 이후 변경된 회원 권한도 확인한다.
		members.lockWorker(memberId);

		// 엔티티의 캐시된 필드 대신 DTO 조회로 현재 정보를 읽는다.
		WonbankMemberLinkRequest currentRequest = identityReader.read(memberId);

		if (!currentRequest.equals(sentRequest)) {
			throw new WonbankMemberLinkException(HttpStatus.CONFLICT, "MEMBER_INFORMATION_CHANGED",
				"원뱅킹 연결 중 회원 정보가 변경되었습니다. " + "정보를 확인하고 다시 시도해 주세요.");
		}

		if (!Long.toString(memberId).equals(response.externalMemberId())) {
			throw new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
		}

		Optional<WonbankMemberLink> existing = links.findLockedByMemberId(memberId);

		Optional<WonbankMemberLink> remoteOwner = links.findByWonbankLinkId(response.linkId());

		if (remoteOwner.isPresent() && remoteOwner.get().getMemberId() != memberId) {
			throw new WonbankMemberLinkException(HttpStatus.CONFLICT, "WONBANK_LINK_OWNER_CONFLICT",
				"다른 보험 회원에게 저장된 원뱅킹 연결입니다.");
		}

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);

		if (existing.isPresent()) {
			WonbankMemberLink link = existing.get();

			// 이전에 조회된 엔티티가 있어도 잠금 후 최신 상태를 사용한다.
			entityManager.refresh(link, LockModeType.PESSIMISTIC_WRITE);

			try {
				link.confirmAgain(response, nowUtc);
			} catch (IllegalStateException exception) {
				throw new WonbankMemberLinkException(HttpStatus.CONFLICT, "WONBANK_CONNECTION_CHANGED",
					"기존과 다른 원뱅킹 연결이 확인되었습니다. " + "연결 상태를 확인해 주세요.");
			}

			links.flush();

			return link;
		}

		WonbankMemberLink link = WonbankMemberLink.confirmed(memberId, response, nowUtc);

		return links.saveAndFlush(link);
	}
}