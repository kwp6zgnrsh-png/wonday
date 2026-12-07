package com.wonday.farm.banking.onewon.entity;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;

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
@Table(name = "wonbank_one_won_verification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WonbankOneWonVerification {

	public enum Status {
		STARTING, PENDING, VERIFIED, EXPIRED, LOCKED, REJECTED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "request_ref", nullable = false, updatable = false, length = 36)
	private String requestRef;

	@Column(name = "start_request_key", nullable = false, updatable = false, length = 100)
	private String startRequestKey;

	@Column(name = "start_request_hmac", nullable = false, updatable = false, length = 64)
	private String startRequestHmac;

	@Nullable
	@Column(name = "verification_ref", length = 36)
	private String verificationRef;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "verification_created_at")
	private LocalDateTime verificationCreatedAt;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "expires_at")
	private LocalDateTime expiresAt;

	@Nullable
	@Column(name = "wonbank_link_id")
	private Long wonbankLinkId;

	@Nullable
	@Column(name = "verified_account_ref", length = 36)
	private String verifiedAccountRef;

	@Nullable
	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "verified_at")
	private LocalDateTime verifiedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "created_at", nullable = false, updatable = false)
	private LocalDateTime createdAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Version
	@Column(nullable = false)
	private long version;

	@Nullable
	@Column(name = "start_request_ciphertext", columnDefinition = "TEXT")
	private String startRequestCiphertext;

	public void attachStartRequestSnapshot(String ciphertext) {
		if (status != Status.STARTING || startRequestCiphertext != null) {
			throw new IllegalStateException("최초 인증 요청 스냅샷은 시작 준비 중 한 번만 저장할 수 있습니다.");
		}

		if (ciphertext == null || ciphertext.length() > 16_384 || !ciphertext.matches("v1:[A-Za-z0-9_-]+")) {

			throw new IllegalArgumentException("암호화된 인증 요청 스냅샷이 올바르지 않습니다.");
		}

		startRequestCiphertext = ciphertext;
	}

	public static WonbankOneWonVerification create(long memberId, String requestRef, String startRequestKey,
		String startRequestHmac, LocalDateTime nowUtc) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID가 필요합니다.");
		}

		String normalizedRef = canonicalUuid(requestRef);

		if (startRequestKey == null || !startRequestKey.matches("[\\x21-\\x7E]{1,100}")) {

			throw new IllegalArgumentException("인증 시작 요청 키가 올바르지 않습니다.");
		}

		if (startRequestHmac == null || !startRequestHmac.matches("[0-9a-f]{64}")) {

			throw new IllegalArgumentException("인증 시작 요청 검증값이 올바르지 않습니다.");
		}

		LocalDateTime now = normalizeTime(nowUtc);

		WonbankOneWonVerification verification = new WonbankOneWonVerification();

		verification.memberId = memberId;
		verification.requestRef = normalizedRef;
		verification.startRequestKey = startRequestKey;
		verification.startRequestHmac = startRequestHmac;
		verification.status = Status.STARTING;
		verification.createdAt = now;
		verification.updatedAt = now;

		return verification;
	}

	public void recordStarted(WonbankOneWonStartResponse response, LocalDateTime nowUtc) {
		Objects.requireNonNull(response, "인증 시작 결과가 필요합니다.");

		LocalDateTime now = normalizeTime(nowUtc);
		LocalDateTime remoteCreated = normalizeTime(
			response.createdAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());
		LocalDateTime remoteExpires = normalizeTime(
			response.expiresAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());

		if (!remoteExpires.isAfter(remoteCreated)) {
			throw new IllegalArgumentException("인증 유효기간이 올바르지 않습니다.");
		}

		if (verificationRef != null) {
			if (!verificationRef.equals(response.verificationRef()) || !remoteCreated.equals(verificationCreatedAt)
				|| !remoteExpires.equals(expiresAt)) {

				throw new IllegalStateException("기존 인증 시작 결과와 다릅니다.");
			}

			// 재전송한 시작 응답으로 완료·만료 상태를 되돌리지 않는다.
			return;
		}

		if (status != Status.STARTING) {
			throw new IllegalStateException("인증 시작 결과를 저장할 수 없는 상태입니다.");
		}

		verificationRef = response.verificationRef();
		verificationCreatedAt = remoteCreated;
		expiresAt = remoteExpires;
		status = Status.PENDING;

		touch(now);
	}

	public void recordVerified(WonbankOneWonConfirmResponse response, LocalDateTime nowUtc) {
		Objects.requireNonNull(response, "인증 완료 결과가 필요합니다.");

		LocalDateTime now = normalizeTime(nowUtc);
		LocalDateTime completed = normalizeTime(
			response.verifiedAt().withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime());

		if (!Objects.equals(verificationRef, response.verificationRef())) {
			throw new IllegalArgumentException("인증 완료 결과의 대상이 다릅니다.");
		}

		if (status == Status.VERIFIED) {
			if (!Objects.equals(wonbankLinkId, response.linkId()) || !Objects.equals(verifiedAccountRef,
				response.accountRef()) || !Objects.equals(verifiedAt, completed)) {

				throw new IllegalStateException("기존 인증 완료 결과와 다릅니다.");
			}

			return;
		}

		if (status != Status.PENDING) {
			throw new IllegalStateException("인증을 완료할 수 없는 상태입니다.");
		}

		if (verificationCreatedAt == null || expiresAt == null || completed.isBefore(verificationCreatedAt)
			|| !completed.isBefore(expiresAt)) {

			throw new IllegalArgumentException("인증 완료 시각이 유효기간을 벗어났습니다.");
		}

		wonbankLinkId = response.linkId();
		verifiedAccountRef = response.accountRef();
		verifiedAt = completed;
		status = Status.VERIFIED;

		touch(now);
	}

	// 원뱅킹이 만료를 확정한 응답을 받은 경우에만 호출한다.
	public void recordExpired(LocalDateTime nowUtc) {
		recordPendingTerminal(Status.EXPIRED, nowUtc);
	}

	// 원뱅킹이 입력 횟수 초과를 확정한 경우에만 호출한다.
	public void recordLocked(LocalDateTime nowUtc) {
		recordPendingTerminal(Status.LOCKED, nowUtc);
	}

	// 통신 실패에는 호출하지 않는다.
	public void recordStartRejected(LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status == Status.REJECTED) {
			return;
		}

		if (status != Status.STARTING) {
			throw new IllegalStateException("시작 전 요청만 거절 상태로 전환할 수 있습니다.");
		}

		status = Status.REJECTED;
		touch(now);
	}

	public void recordCancelled(LocalDateTime nowUtc) {
		recordPendingTerminal(Status.REJECTED, nowUtc);
	}

	private void recordPendingTerminal(Status target, LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (status == target) {
			return;
		}

		if (status != Status.PENDING) {
			throw new IllegalStateException("대기 중인 인증만 종료할 수 있습니다.");
		}

		status = target;
		touch(now);
	}

	private void touch(LocalDateTime now) {
		if (now.isAfter(updatedAt)) {
			updatedAt = now;
		}
	}

	private static String canonicalUuid(String value) {
		Objects.requireNonNull(value, "요청 참조값이 필요합니다.");

		String normalized = UUID.fromString(value).toString();

		if (!normalized.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException("요청 참조값이 올바르지 않습니다.");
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
		return "WonbankOneWonVerification[REDACTED]";
	}
}