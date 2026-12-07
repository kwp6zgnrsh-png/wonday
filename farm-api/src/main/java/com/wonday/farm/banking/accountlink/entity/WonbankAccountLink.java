package com.wonday.farm.banking.accountlink.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import com.wonday.farm.member.MemberRole;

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

	/* kwp6zgnrsh */
	public enum Purpose {
		SALARY_PAYMENT, SALARY_RECEIVE;

		public static Purpose forRole(MemberRole role) {
			return switch (Objects.requireNonNull(role)) {
				case EMPLOYER -> SALARY_PAYMENT;
				case WORKER -> SALARY_RECEIVE;
			};
		}
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "member_link_id", nullable = false, updatable = false)
	private long memberLinkId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, updatable = false, length = 32)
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

	public static WonbankAccountLink create(long memberId, long memberLinkId, Purpose purpose, String accountRef,
		String grantRef, String consentVersion, @Nullable LocalDateTime expiresAtUtc, LocalDateTime checkedAtUtc,
		LocalDateTime nowUtc) {
		if (memberId <= 0 || memberLinkId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID와 회원 연결 ID가 필요합니다.");
		}

		Objects.requireNonNull(purpose, "급여 계좌 목적이 필요합니다.");

		WonbankAccountLink link = new WonbankAccountLink();

		link.memberId = memberId;
		link.memberLinkId = memberLinkId;
		link.purpose = purpose;

		link.assignSetting(accountRef, grantRef, consentVersion, expiresAtUtc, checkedAtUtc, nowUtc);

		return link;
	}

	public void replace(String accountRef, String grantRef, String consentVersion, @Nullable LocalDateTime expiresAtUtc,
		LocalDateTime checkedAtUtc, LocalDateTime nowUtc) {
		LocalDateTime checked = normalizeTime(checkedAtUtc);
		LocalDateTime now = normalizeTime(nowUtc);

		if (checked.isBefore(verifiedAt)) {
			throw new IllegalStateException("이전 검증 결과로 최신 계좌 설정을 변경할 수 없습니다.");
		}

		if (now.isBefore(linkedAt)) {
			throw new IllegalArgumentException("계좌 변경 시각이 기존 설정 시각보다 빠릅니다.");
		}

		assignSetting(accountRef, grantRef, consentVersion, expiresAtUtc, checked, now);
	}

	public void unlink(LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (unlinkedAt != null) {
			return;
		}

		// 시계가 뒤로 이동해도 DB의 해제 시각 제약을 보존한다.
		unlinkedAt = now.isBefore(linkedAt) ? linkedAt : now;
	}

	public boolean isConfigured() {
		return unlinkedAt == null;
	}

	public boolean isUsableAt(LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		return isConfigured() && (expiresAt == null || expiresAt.isAfter(now));
	}

	private void assignSetting(String accountRef, String grantRef, String consentVersion,
		@Nullable LocalDateTime expiresAtUtc, LocalDateTime checkedAtUtc, LocalDateTime nowUtc) {
		String normalizedAccount = canonicalUuid(accountRef);
		String normalizedGrant = canonicalUuid(grantRef);

		if (!"v1".equals(consentVersion)) {
			throw new IllegalArgumentException("지원하지 않는 계좌 동의 버전입니다.");
		}

		LocalDateTime checked = normalizeTime(checkedAtUtc);
		LocalDateTime now = normalizeTime(nowUtc);

		LocalDateTime expires = expiresAtUtc == null ? null : normalizeTime(expiresAtUtc);

		if (expires != null && (!expires.isAfter(checked) || !expires.isAfter(now))) {

			throw new IllegalArgumentException("이미 만료됐거나 유효기간이 잘못된 계좌 동의입니다.");
		}

		// 모든 검증이 끝난 뒤 설정을 함께 변경한다.
		this.accountRef = normalizedAccount;
		this.grantRef = normalizedGrant;
		this.consentVersion = consentVersion;
		this.expiresAt = expires;
		this.linkedAt = now;
		this.verifiedAt = checked;
		this.unlinkedAt = null;
	}

	private static String canonicalUuid(String value) {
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
		LocalDateTime normalized = Objects.requireNonNull(value, "시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.getYear() < 1000 || normalized.getYear() > 9999) {

			throw new IllegalArgumentException("시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "WonbankAccountLink[REDACTED]";
	}
}