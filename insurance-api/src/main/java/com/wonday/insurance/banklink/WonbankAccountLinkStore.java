package com.wonday.insurance.banklink;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;
import com.wonday.insurance.banking.WonbankAccountGrantVerificationResponse;
import com.wonday.insurance.banking.WonbankCommunicationException;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkStore {

	private final MemberAccessService members;
	private final WonbankMemberLinkRepository memberLinks;
	private final WonbankAccountLinkRepository accountLinks;
	private final EntityManager entityManager;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public WonbankAccountLink confirm(WonbankAccountLinkPreparation preparation,
		WonbankAccountGrantVerificationResponse response) {
		Objects.requireNonNull(preparation, "계좌 연결 준비 정보가 필요합니다.");
		Objects.requireNonNull(response, "원뱅킹 동의 검증 결과가 필요합니다.");

		validateResponse(preparation, response);

		long memberId = preparation.memberId();

		// 최초 등록에는 계좌 설정 행이 없으므로 회원부터 잠근다.
		members.lockWorker(memberId);

		// 잠금 조회에서 캐시된 회원 엔티티를 사용했을 가능성이 있으므로
		// DTO 조회를 사용하는 권한 검사로 현재 역할을 다시 확인한다.
		members.requireWorker(memberId);

		WonbankMemberLink memberLink = memberLinks.findLockedByMemberId(memberId).orElseThrow(this::memberLinkChanged);

		entityManager.refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);

		validateMemberLink(preparation, memberLink);

		Optional<WonbankAccountLink> existing = accountLinks.findForUpdateByMemberIdAndPurpose(memberId,
			preparation.request().scope());

		LocalDateTime nowUtc = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime verifiedAtUtc = toUtc(response.checkedAt());

		LocalDateTime expiresAtUtc = response.expiresAt() == null ? null : toUtc(response.expiresAt());

		// 원격 검증 이후 로컬 저장 전에 만료된 경우도 거절한다.
		if (expiresAtUtc != null && !expiresAtUtc.isAfter(nowUtc)) {
			throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_GRANT_EXPIRED",
				"계좌 동의가 만료되었습니다. 새 동의를 생성해 주세요.");
		}

		if (existing.isPresent()) {
			WonbankAccountLink accountLink = existing.get();

			entityManager.refresh(accountLink, LockModeType.PESSIMISTIC_WRITE);

			Long expectedVersion = preparation.expectedVersion();

			if (expectedVersion == null || accountLink.getVersion() != expectedVersion.longValue()
				|| accountLink.getMemberLinkId() != memberLink.getId()) {
				throw accountSettingChanged();
			}

			try {
				accountLink.reconnect(response.accountRef(), response.grantRef(), response.consentVersion(),
					expiresAtUtc, verifiedAtUtc, nowUtc);
			} catch (IllegalArgumentException exception) {
				throw accountSettingChanged();
			}

			accountLinks.flush();

			return accountLink;
		}

		// 준비 시점에는 있던 설정이 사라졌다면 자동으로 재생성하지 않는다.
		if (preparation.expectedVersion() != null) {
			throw accountSettingChanged();
		}

		WonbankAccountLink accountLink = WonbankAccountLink.connect(memberId, memberLink.getId(), response.scope(),
			response.accountRef(), response.grantRef(), response.consentVersion(), expiresAtUtc, verifiedAtUtc, nowUtc);

		return accountLinks.saveAndFlush(accountLink);
	}

	private void validateResponse(WonbankAccountLinkPreparation preparation,
		WonbankAccountGrantVerificationResponse response) {
		WonbankAccountGrantVerificationRequest request = preparation.request();

		if (!Long.toString(preparation.memberId()).equals(request.externalMemberId())
			|| response.linkId() != preparation.wonbankLinkId() || !response.customerRef()
			.equals(preparation.customerRef()) || !response.externalMemberId().equals(request.externalMemberId())
			|| !response.accountRef().equals(request.accountRef()) || !response.grantRef().equals(request.grantRef())
			|| response.scope() != request.scope()) {
			throw new WonbankCommunicationException(Reason.INVALID_RESPONSE);
		}
	}

	private void validateMemberLink(WonbankAccountLinkPreparation preparation, WonbankMemberLink current) {
		if (current.getId() != preparation.memberLinkId() || current.getMemberId() != preparation.memberId()
			|| current.getWonbankLinkId() != preparation.wonbankLinkId() || !current.getWonbankCustomerRef()
			.equals(preparation.customerRef())) {
			throw memberLinkChanged();
		}
	}

	private LocalDateTime toUtc(java.time.OffsetDateTime value) {
		return value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
	}

	private WonbankAccountLinkException memberLinkChanged() {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_MEMBER_LINK_CHANGED",
			"원뱅킹 회원 연결이 변경되었습니다. 다시 시도해 주세요.");
	}

	private WonbankAccountLinkException accountSettingChanged() {
		return new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_SETTING_CHANGED",
			"계좌 설정이 변경되었습니다. 현재 설정을 확인하고 다시 시도해 주세요.");
	}
}