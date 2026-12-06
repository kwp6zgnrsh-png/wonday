package com.wonday.insurance.premium;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
@Table(name = "premium_auto_payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class PremiumAutoPayment {

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "contract_id", nullable = false, updatable = false)
	private long contractId;

	@Column(nullable = false)
	private boolean enabled;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "enabled_at")
	private LocalDateTime enabledAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "disabled_at")
	private LocalDateTime disabledAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	static PremiumAutoPayment create(long contractId, LocalDateTime nowUtc) {
		if (contractId <= 0) {
			throw new IllegalArgumentException("유효한 보험 계약 ID가 필요합니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		PremiumAutoPayment setting = new PremiumAutoPayment();

		setting.contractId = contractId;
		setting.enabled = false;
		setting.createdAt = now;
		setting.updatedAt = now;

		return setting;
	}

	void enable(LocalDateTime nowUtc) {
		if (enabled) {
			return;
		}

		LocalDateTime changedAt = nextChangeTime(nowUtc);

		enabled = true;
		enabledAt = changedAt;
		updatedAt = changedAt;
	}

	void disable(LocalDateTime nowUtc) {
		if (!enabled) {
			return;
		}

		LocalDateTime changedAt = nextChangeTime(nowUtc);

		enabled = false;
		disabledAt = changedAt;
		updatedAt = changedAt;
	}

	private LocalDateTime nextChangeTime(LocalDateTime nowUtc) {
		LocalDateTime changedAt = normalizeTime(nowUtc);

		// 시스템 시계가 뒤로 조정돼도 설정 변경 시각을 되돌리지 않는다.
		if (updatedAt.isAfter(changedAt)) {
			changedAt = updatedAt;
		}

		if (enabledAt != null && enabledAt.isAfter(changedAt)) {
			changedAt = enabledAt;
		}

		if (disabledAt != null && disabledAt.isAfter(changedAt)) {
			changedAt = disabledAt;
		}

		return changedAt;
	}

	private static LocalDateTime normalizeTime(LocalDateTime value) {
		LocalDateTime normalized = Objects.requireNonNull(value, "설정 변경 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		if (normalized.isBefore(MYSQL_MIN) || normalized.isAfter(MYSQL_MAX)) {
			throw new IllegalArgumentException("설정 변경 시각이 DB 저장 범위를 벗어났습니다.");
		}

		return normalized;
	}

	@Override
	public String toString() {
		return "PremiumAutoPayment[REDACTED]";
	}
}