package com.wonday.wonbankapi.onewon.entity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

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

@Entity
@Table(name = "one_won_verification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OneWonVerification {

	public enum Status {
		PENDING, VERIFIED, EXPIRED, LOCKED, CANCELLED
	}

	public enum CodeCheckResult {
		MATCHED, MISMATCH, LOCKED, EXPIRED, ALREADY_VERIFIED, CANCELLED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "verification_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	private String verificationRef;

	@Column(name = "request_id", nullable = false)
	private Long requestId;

	@Enumerated(EnumType.STRING)
	@Column(name = "client_service", nullable = false, length = 16)
	private ClientService clientService;

	@Column(name = "external_member_id", nullable = false, length = 100)
	private String externalMemberId;

	@Column(name = "customer_id", nullable = false)
	private Long customerId;

	@Column(name = "account_id", nullable = false)
	private Long accountId;

	@Column(name = "transaction_id", nullable = false)
	private Long transactionId;

	@Getter(AccessLevel.NONE)
	@Column(name = "code_hmac", nullable = false, length = 64, columnDefinition = "char(64)")
	private String codeHmac;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@Column(name = "failed_attempts", nullable = false)
	private int failedAttempts;

	@Column(name = "max_attempts", nullable = false)
	private int maxAttempts;

	@Column(name = "link_id")
	private Long linkId;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Column(name = "expires_at", nullable = false)
	private LocalDateTime expiresAt;

	@Column(name = "verified_at")
	private LocalDateTime verifiedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public OneWonVerification(String verificationRef, Long requestId, ClientService clientService,
		String externalMemberId, Long customerId, Long accountId, Long transactionId, String codeHmac, int maxAttempts,
		LocalDateTime createdAt, LocalDateTime expiresAt) {
		if (verificationRef == null) {
			throw new IllegalArgumentException("인증 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(verificationRef).toString();

		if (!canonicalRef.equalsIgnoreCase(verificationRef)) {
			throw new IllegalArgumentException("인증 참조값은 UUID 형식이어야 합니다.");
		}

		if (clientService != ClientService.FARM && clientService != ClientService.INSURANCE) {
			throw new IllegalArgumentException("농업 또는 보험 서비스만 인증을 요청할 수 있습니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		if (codeHmac == null || !codeHmac.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("인증번호 검증값은 소문자 16진수 64자리여야 합니다.");
		}

		if (maxAttempts <= 0) {
			throw new IllegalArgumentException("최대 실패 횟수는 0보다 커야 합니다.");
		}

		LocalDateTime normalizedCreatedAt = normalizeTime(createdAt);
		LocalDateTime normalizedExpiresAt = normalizeTime(expiresAt);

		if (!normalizedExpiresAt.isAfter(normalizedCreatedAt)) {
			throw new IllegalArgumentException("만료 시각은 생성 시각보다 늦어야 합니다.");
		}

		this.verificationRef = canonicalRef;
		this.requestId = positiveId(requestId);
		this.clientService = clientService;
		this.externalMemberId = externalMemberId;
		this.customerId = positiveId(customerId);
		this.accountId = positiveId(accountId);
		this.transactionId = positiveId(transactionId);
		this.codeHmac = codeHmac;
		this.maxAttempts = maxAttempts;
		this.failedAttempts = 0;
		this.status = Status.PENDING;
		this.createdAt = normalizedCreatedAt;
		this.expiresAt = normalizedExpiresAt;
	}

	public CodeCheckResult checkCode(String candidateHmac, LocalDateTime nowUtc) {
		LocalDateTime now = validateCurrentTime(nowUtc);

		switch (status) {
			case VERIFIED:
				return CodeCheckResult.ALREADY_VERIFIED;
			case LOCKED:
				return CodeCheckResult.LOCKED;
			case EXPIRED:
				return CodeCheckResult.EXPIRED;
			case CANCELLED:
				return CodeCheckResult.CANCELLED;
			case PENDING:
				break;
		}

		if (!now.isBefore(expiresAt)) {
			status = Status.EXPIRED;
			return CodeCheckResult.EXPIRED;
		}

		if (matchesCodeHmac(candidateHmac)) {
			return CodeCheckResult.MATCHED;
		}

		failedAttempts++;

		if (failedAttempts >= maxAttempts) {
			status = Status.LOCKED;
			return CodeCheckResult.LOCKED;
		}

		return CodeCheckResult.MISMATCH;
	}

	public void verify(String candidateHmac, Long linkId, LocalDateTime nowUtc) {
		LocalDateTime now = validateCurrentTime(nowUtc);

		if (status != Status.PENDING) {
			throw new IllegalStateException("대기 중인 인증만 완료할 수 있습니다.");
		}

		if (!now.isBefore(expiresAt)) {
			throw new IllegalStateException("인증 유효기간이 만료되었습니다.");
		}

		// 완료 처리에서도 검증값을 확인하여 번호 검증 없이 완료하지 못하게 한다.
		if (!matchesCodeHmac(candidateHmac)) {
			throw new IllegalArgumentException("인증번호 검증값이 일치하지 않습니다.");
		}

		Long validatedLinkId = positiveId(linkId);

		this.linkId = validatedLinkId;
		this.verifiedAt = now;
		this.status = Status.VERIFIED;
	}

	public boolean expireIfNecessary(LocalDateTime nowUtc) {
		LocalDateTime now = validateCurrentTime(nowUtc);

		if (status == Status.PENDING && !now.isBefore(expiresAt)) {
			status = Status.EXPIRED;
			return true;
		}

		return false;
	}

	public void cancel(LocalDateTime nowUtc) {
		LocalDateTime now = validateCurrentTime(nowUtc);

		if (status != Status.PENDING) {
			return;
		}

		status = now.isBefore(expiresAt) ? Status.CANCELLED : Status.EXPIRED;
	}

	private boolean matchesCodeHmac(String candidateHmac) {
		if (candidateHmac == null || !candidateHmac.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("인증번호 검증값 형식이 올바르지 않습니다.");
		}

		return MessageDigest.isEqual(codeHmac.getBytes(StandardCharsets.US_ASCII),
			candidateHmac.getBytes(StandardCharsets.US_ASCII));
	}

	private LocalDateTime validateCurrentTime(LocalDateTime nowUtc) {
		LocalDateTime now = normalizeTime(nowUtc);

		if (now.isBefore(createdAt)) {
			throw new IllegalArgumentException("처리 시각은 인증 생성 시각보다 빠를 수 없습니다.");
		}

		return now;
	}

	private static Long positiveId(Long id) {
		if (id == null || id <= 0) {
			throw new IllegalArgumentException("참조 ID는 양수여야 합니다.");
		}

		return id;
	}

	private static LocalDateTime normalizeTime(LocalDateTime time) {
		return Objects.requireNonNull(time, "인증 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}
}