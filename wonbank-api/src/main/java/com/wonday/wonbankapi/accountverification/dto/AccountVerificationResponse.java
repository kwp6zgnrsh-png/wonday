package com.wonday.wonbankapi.accountverification.dto;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

import com.wonday.wonbankapi.accountverification.entity.AccountVerification;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;

public record AccountVerificationResponse(String verificationRef, Result result, String accountRef, String bankCode,
										  String failureCode, OffsetDateTime checkedAt) {

	public static AccountVerificationResponse from(AccountVerification verification, String accountRef) {
		Objects.requireNonNull(verification, "계좌 확인 기록이 필요합니다.");

		boolean verified = verification.getResult() == Result.VERIFIED;

		if (verified && (accountRef == null || accountRef.isBlank())) {
			throw new IllegalArgumentException("확인 성공에는 계좌 참조값이 필요합니다.");
		}

		return new AccountVerificationResponse(verification.getVerificationRef(), verification.getResult(),
			verified ? accountRef : null, verified ? verification.getBankCode() : null, verification.getFailureCode(),
			verification.getCheckedAt().atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}
}