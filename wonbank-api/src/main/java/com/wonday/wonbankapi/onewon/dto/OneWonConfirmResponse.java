package com.wonday.wonbankapi.onewon.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;

public record OneWonConfirmResponse(
	String verificationRef,
	Status status,
	Long linkId,
	String accountRef,
	OffsetDateTime verifiedAt
) {

	public static OneWonConfirmResponse from(
		OneWonVerification verification,
		BankAccount account
	) {
		Objects.requireNonNull(verification, "인증 요청이 필요합니다.");
		Objects.requireNonNull(account, "인증한 계좌가 필요합니다.");

		if (verification.getStatus() != Status.VERIFIED
			|| verification.getLinkId() == null
			|| verification.getVerifiedAt() == null) {
			throw new IllegalStateException(
				"회원 연결까지 완료된 인증만 성공 응답으로 반환할 수 있습니다.");
		}

		if (!verification.getAccountId().equals(account.getId())
			|| !verification.getCustomerId().equals(account.getCustomerId())) {
			throw new IllegalArgumentException(
				"인증 대상과 응답 계좌의 소유자가 일치하지 않습니다.");
		}

		return new OneWonConfirmResponse(
			verification.getVerificationRef(),
			verification.getStatus(),
			verification.getLinkId(),
			account.getAccountRef(),
			verification.getVerifiedAt()
				.atOffset(ZoneOffset.UTC)
				.withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}
}