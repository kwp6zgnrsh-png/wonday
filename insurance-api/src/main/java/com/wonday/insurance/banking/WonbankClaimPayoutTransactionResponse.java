package com.wonday.insurance.banking;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/* kwp6zgnrsh */
public record WonbankClaimPayoutTransactionResponse(String transactionRef, String transactionType,
													String businessReference, String sourceAccountRef,
													String destinationAccountRef, long amount, String currency,
													Status status, @Nullable String failureCode,
													OffsetDateTime requestedAt, @Nullable OffsetDateTime completedAt) {

	/* kwp6zgnrsh */
	public enum Status {
		REQUESTED, PROCESSING, SUCCEEDED, FAILED
	}

	private static final LocalDateTime MYSQL_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);

	private static final LocalDateTime MYSQL_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	public WonbankClaimPayoutTransactionResponse {
		transactionRef = WonbankClaimPayoutRequest.canonicalUuid(transactionRef);

		sourceAccountRef = WonbankClaimPayoutRequest.canonicalUuid(sourceAccountRef);

		destinationAccountRef = WonbankClaimPayoutRequest.canonicalUuid(destinationAccountRef);

		if (!"CLAIM_PAYOUT".equals(transactionType) || businessReference == null || businessReference.isBlank()
			|| businessReference.length() > 100 || amount <= 0 || !"KRW".equals(currency)) {

			throw new IllegalArgumentException("보험금 지급 거래 조회 응답이 올바르지 않습니다.");
		}

		Objects.requireNonNull(status, "거래 상태가 필요합니다.");

		requireStorableTime(requestedAt);

		if (completedAt != null) {
			requireStorableTime(completedAt);
		}

		if (status == Status.SUCCEEDED && (completedAt == null || failureCode != null)) {

			throw new IllegalArgumentException("성공 거래의 완료 정보가 올바르지 않습니다.");
		}

		if ((status == Status.REQUESTED || status == Status.PROCESSING) && completedAt != null) {

			throw new IllegalArgumentException("처리 중인 거래에는 완료 시각을 설정할 수 없습니다.");
		}

		if (failureCode != null && (status != Status.FAILED || !failureCode.matches("[A-Z0-9_]{1,64}"))) {

			throw new IllegalArgumentException("거래 실패 정보가 올바르지 않습니다.");
		}
	}

	public WonbankClaimPayoutResponse toPaymentResponse(long payoutId) {
		if (payoutId <= 0 || !("claim-payout:" + payoutId).equals(businessReference) || status != Status.SUCCEEDED) {

			throw new IllegalStateException("해당 지급 건의 성공 거래만 완료 결과로 변환할 수 있습니다.");
		}

		return new WonbankClaimPayoutResponse(payoutId, transactionRef, sourceAccountRef, destinationAccountRef, amount,
			currency, Objects.requireNonNull(completedAt));
	}

	private static void requireStorableTime(OffsetDateTime value) {
		if (value == null) {
			throw new IllegalArgumentException("거래 시각이 필요합니다.");
		}

		LocalDateTime utc = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		if (utc.isBefore(MYSQL_MIN) || utc.isAfter(MYSQL_MAX) || utc.getNano() % 1_000 != 0) {

			throw new IllegalArgumentException("거래 시각을 저장할 수 없습니다.");
		}
	}

	@Override
	public String toString() {
		return "WonbankClaimPayoutTransactionResponse[REDACTED]";
	}
}