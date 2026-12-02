package com.wonday.wonbankapi.memberlink.entity;

import java.time.LocalDateTime;
import java.util.Objects;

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
@Table(name = "external_member_link")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExternalMemberLink {

	public enum ServiceCode {
		FARM, INSURANCE
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "customer_id", nullable = false)
	private Long customerId;

	@Enumerated(EnumType.STRING)
	@Column(name = "service_code", nullable = false, length = 16)
	private ServiceCode serviceCode;

	@Column(name = "external_member_id", nullable = false, length = 100)
	private String externalMemberId;

	@Column(name = "linked_at", nullable = false)
	private LocalDateTime linkedAt;

	@Column(name = "revoked_at")
	private LocalDateTime revokedAt;

	public ExternalMemberLink(Long customerId, ServiceCode serviceCode, String externalMemberId,
		LocalDateTime linkedAt) {
		if (customerId == null || customerId <= 0) {
			throw new IllegalArgumentException("유효한 고객 ID가 필요합니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		this.customerId = customerId;
		this.serviceCode = Objects.requireNonNull(serviceCode, "서비스 구분이 필요합니다.");
		this.externalMemberId = externalMemberId;
		this.linkedAt = Objects.requireNonNull(linkedAt, "연결 시각이 필요합니다.");
	}

	public boolean isActive() {
		return revokedAt == null;
	}

	public void revoke(LocalDateTime nowUtc) {
		Objects.requireNonNull(nowUtc, "철회 시각이 필요합니다.");

		if (revokedAt != null) {
			return;
		}

		if (nowUtc.isBefore(linkedAt)) {
			throw new IllegalArgumentException("철회 시각은 연결 시각보다 빠를 수 없습니다.");
		}

		this.revokedAt = nowUtc;
	}
}