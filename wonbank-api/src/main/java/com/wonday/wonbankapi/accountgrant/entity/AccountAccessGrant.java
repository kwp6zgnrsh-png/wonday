package com.wonday.wonbankapi.accountgrant.entity;

import java.time.LocalDateTime;
import java.util.Objects;
import java.util.UUID;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "account_access_grant")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountAccessGrant {

	public enum Scope {
		ACCOUNT_VERIFY, BALANCE_READ, TRANSACTION_READ, PREMIUM_PAYMENT, PAYOUT_RECEIVE, TRANSFER, SALARY_PAYMENT, SALARY_RECEIVE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "grant_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	private String grantRef;

	@Column(name = "link_id", nullable = false)
	private Long linkId;

	@Column(name = "customer_id", nullable = false)
	private Long customerId;

	@Enumerated(EnumType.STRING)
	@Column(name = "service_code", nullable = false, length = 16)
	private ServiceCode serviceCode;

	@Column(name = "account_id", nullable = false)
	private Long accountId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private Scope scope;

	@Column(name = "consent_version", nullable = false, length = 64)
	private String consentVersion;

	@Column(name = "granted_at", nullable = false)
	private LocalDateTime grantedAt;

	@Column(name = "expires_at")
	private LocalDateTime expiresAt;

	@Column(name = "revoked_at")
	private LocalDateTime revokedAt;

	public AccountAccessGrant(Long linkId, Long customerId, ServiceCode serviceCode, Long accountId, Scope scope,
		String consentVersion, LocalDateTime grantedAt, LocalDateTime expiresAt) {
		if (linkId == null || linkId <= 0 || customerId == null || customerId <= 0 || accountId == null
			|| accountId <= 0) {
			throw new IllegalArgumentException("유효한 회원 연결·고객·계좌 ID가 필요합니다.");
		}

		String normalizedVersion = consentVersion == null ? "" : consentVersion.strip();

		if (normalizedVersion.isEmpty() || normalizedVersion.length() > 64) {
			throw new IllegalArgumentException("동의 버전은 1~64자여야 합니다.");
		}

		if (grantedAt == null || (expiresAt != null && !expiresAt.isAfter(grantedAt))) {
			throw new IllegalArgumentException("유효한 동의 시각과 만료 시각이 필요합니다.");
		}

		this.grantRef = UUID.randomUUID().toString();
		this.linkId = linkId;
		this.customerId = customerId;
		this.serviceCode = Objects.requireNonNull(serviceCode, "서비스 구분이 필요합니다.");
		this.accountId = accountId;
		this.scope = Objects.requireNonNull(scope, "허용 목적이 필요합니다.");
		this.consentVersion = normalizedVersion;
		this.grantedAt = grantedAt;
		this.expiresAt = expiresAt;
	}

	public boolean isUsableAt(LocalDateTime nowUtc) {
		Objects.requireNonNull(nowUtc, "확인 시각이 필요합니다.");

		return revokedAt == null && !nowUtc.isBefore(grantedAt) && (expiresAt == null || nowUtc.isBefore(expiresAt));
	}

	public void revoke(LocalDateTime nowUtc) {
		Objects.requireNonNull(nowUtc, "철회 시각이 필요합니다.");

		if (revokedAt != null) {
			return;
		}

		if (nowUtc.isBefore(grantedAt)) {
			throw new IllegalArgumentException("철회 시각은 동의 시각보다 빠를 수 없습니다.");
		}

		this.revokedAt = nowUtc;
	}
}