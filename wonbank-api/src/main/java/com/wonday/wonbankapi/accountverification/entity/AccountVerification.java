package com.wonday.wonbankapi.accountverification.entity;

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

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "account_verification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AccountVerification {

	public enum Result {
		VERIFIED, NOT_FOUND, OWNER_MISMATCH, INACTIVE, NOT_AUTHORIZED, UNAVAILABLE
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

	@Column(name = "grant_id")
	private Long grantId;

	@Column(name = "account_id")
	private Long accountId;

	@Column(name = "bank_code", length = 3, columnDefinition = "char(3)")
	private String bankCode;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 24)
	private Result result;

	@Column(name = "failure_code", length = 64)
	private String failureCode;

	@Column(name = "checked_at", nullable = false)
	private LocalDateTime checkedAt;

	private AccountVerification(Long requestId, ClientService clientService, Long grantId, Long accountId,
		String bankCode, Result result, String failureCode, LocalDateTime checkedAt) {
		if (requestId == null || requestId <= 0) {
			throw new IllegalArgumentException("유효한 요청 기록 ID가 필요합니다.");
		}

		if (grantId != null && grantId <= 0) {
			throw new IllegalArgumentException("동의 ID는 양수여야 합니다.");
		}

		if (accountId != null && accountId <= 0) {
			throw new IllegalArgumentException("계좌 ID는 양수여야 합니다.");
		}

		if (grantId != null && accountId == null) {
			throw new IllegalArgumentException("동의를 기록하려면 계좌 ID가 필요합니다.");
		}

		if (bankCode != null && !bankCode.matches("[0-9]{3}")) {
			throw new IllegalArgumentException("은행 코드는 숫자 3자리여야 합니다.");
		}

		if (failureCode != null && !failureCode.matches("[\\x21-\\x7E]{1,64}")) {
			throw new IllegalArgumentException("실패 코드는 공백 없는 ASCII 문자 1~64자여야 합니다.");
		}

		Objects.requireNonNull(result, "확인 결과가 필요합니다.");

		if (result == Result.VERIFIED && (grantId == null || accountId == null || bankCode == null
			|| failureCode != null)) {
			throw new IllegalArgumentException("확인 성공에는 동의·계좌·은행 코드가 필요하며 실패 코드는 없어야 합니다.");
		}

		if (result == Result.UNAVAILABLE && failureCode == null) {
			throw new IllegalArgumentException("처리 불가 결과에는 실패 코드가 필요합니다.");
		}

		this.verificationRef = UUID.randomUUID().toString();
		this.requestId = requestId;
		this.clientService = Objects.requireNonNull(clientService, "요청 서비스가 필요합니다.");
		this.grantId = grantId;
		this.accountId = accountId;
		this.bankCode = bankCode;
		this.result = result;
		this.failureCode = failureCode;
		this.checkedAt = Objects.requireNonNull(checkedAt, "확인 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}

	public static AccountVerification verified(Long requestId, ClientService clientService, Long grantId,
		Long accountId, String bankCode, LocalDateTime checkedAt) {
		return new AccountVerification(requestId, clientService, grantId, accountId, bankCode, Result.VERIFIED, null,
			checkedAt);
	}

	public static AccountVerification rejected(Long requestId, ClientService clientService, Result result,
		String failureCode, LocalDateTime checkedAt) {
		if (result == Result.VERIFIED) {
			throw new IllegalArgumentException("확인 성공은 verified 메서드를 사용해야 합니다.");
		}

		return new AccountVerification(requestId, clientService, null, null, null, result, failureCode, checkedAt);
	}
}