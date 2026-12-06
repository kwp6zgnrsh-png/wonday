package com.wonday.insurance.banklink;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "wonbank_account_link")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WonbankAccountLink {

	public enum Purpose {
		PREMIUM_PAYMENT, PAYOUT_RECEIVE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false)
	private long memberId;

	@Column(name = "member_link_id", nullable = false)
	private long memberLinkId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private Purpose purpose;

	@Column(name = "account_ref", nullable = false, length = 36)
	private String accountRef;

	@Column(name = "grant_ref", nullable = false, length = 36)
	private String grantRef;

	@Column(name = "consent_version", nullable = false, length = 64)
	private String consentVersion;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "expires_at")
	private LocalDateTime expiresAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "linked_at", nullable = false)
	private LocalDateTime linkedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "verified_at", nullable = false)
	private LocalDateTime verifiedAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "unlinked_at")
	private LocalDateTime unlinkedAt;

	@Version
	@Column(nullable = false)
	private long version;

	static WonbankAccountLink connect(long memberId, long memberLinkId, Purpose purpose, String accountRef,
		String grantRef, String consentVersion, @Nullable LocalDateTime expiresAtUtc, LocalDateTime verifiedAtUtc,
		LocalDateTime nowUtc) {
		if (memberId <= 0 || memberLinkId <= 0) {
			throw new IllegalArgumentException("유효한 보험 회원과 회원 연결 ID가 필요합니다.");
		}

		WonbankAccountLink link = new WonbankAccountLink();

		link.memberId = memberId;
		link.memberLinkId = memberLinkId;
		link.purpose = Objects.requireNonNull(purpose, "계좌 사용 목적이 필요합니다.");

		link.apply(accountRef, grantRef, consentVersion, expiresAtUtc, verifiedAtUtc, nowUtc);

		return link;
	}

	void reconnect(String accountRef, String grantRef, String consentVersion, @Nullable LocalDateTime expiresAtUtc,
		LocalDateTime verifiedAtUtc, LocalDateTime nowUtc) {
		apply(accountRef, grantRef, consentVersion, expiresAtUtc, verifiedAtUtc, nowUtc);
	}

	void unlink(LocalDateTime nowUtc) {
		if (unlinkedAt != null) {
			return;
		}

		LocalDateTime unlinked = normalizeTime(nowUtc);

		// 시스템 시계가 뒤로 조정돼도 연결 시각보다 앞서 해제하지 않는다.
		unlinkedAt = unlinked.isBefore(linkedAt) ? linkedAt : unlinked;
	}

	boolean isConfigured() {
		return unlinkedAt == null;
	}

	private void apply(String requestedAccountRef, String requestedGrantRef, String requestedConsentVersion,
		@Nullable LocalDateTime expiresAtUtc, LocalDateTime verifiedAtUtc, LocalDateTime nowUtc) {
		String normalizedAccountRef = normalizeUuid(requestedAccountRef);
		String normalizedGrantRef = normalizeUuid(requestedGrantRef);

		if (!"v1".equals(requestedConsentVersion)) {
			throw new IllegalArgumentException("지원하지 않는 계좌 동의 버전입니다.");
		}

		LocalDateTime verified = normalizeTime(verifiedAtUtc);
		LocalDateTime connected = normalizeTime(nowUtc);
		LocalDateTime expiration = expiresAtUtc == null ? null : normalizeTime(expiresAtUtc);

		if (expiration != null && (!expiration.isAfter(verified) || !expiration.isAfter(connected))) {
			throw new IllegalArgumentException("이미 만료된 계좌 동의를 연결할 수 없습니다.");
		}

		if (verifiedAt != null && verified.isBefore(verifiedAt)) {
			throw new IllegalArgumentException("이전 검증 결과로 계좌 설정을 변경할 수 없습니다.");
		}

		boolean sameActiveSetting = linkedAt != null && unlinkedAt == null && normalizedAccountRef.equals(accountRef)
			&& normalizedGrantRef.equals(grantRef);

		accountRef = normalizedAccountRef;
		grantRef = normalizedGrantRef;
		consentVersion = requestedConsentVersion;
		expiresAt = expiration;
		verifiedAt = verified;

		if (!sameActiveSetting) {
			linkedAt = connected;
		}

		unlinkedAt = null;
	}

	private static String normalizeUuid(String value) {
		if (value == null) {
			throw new IllegalArgumentException("계좌와 동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("계좌와 동의 참조값은 UUID 형식이어야 합니다.");
		}

		return normalized;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		return Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}

	@Override
	public String toString() {
		return "WonbankAccountLink[REDACTED]";
	}
}