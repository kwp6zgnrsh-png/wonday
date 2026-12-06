package com.wonday.wonbankapi.payout.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;
import com.wonday.wonbankapi.payout.dto.deserializer.ClaimPayoutAttemptNumberDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record ClaimPayoutRequest(@JsonDeserialize(using = StrictLongDeserializer.class) long payoutId,

								 String externalMemberId, String grantRef,

								 @JsonDeserialize(using = StrictLongDeserializer.class) long amount,

								 @JsonDeserialize(using = ClaimPayoutAttemptNumberDeserializer.class) long attemptNumber) {

	public ClaimPayoutRequest {
		if (payoutId <= 0 || amount <= 0 || attemptNumber <= 0) {
			throw new IllegalArgumentException("지급 ID·금액·시도 번호는 양수여야 합니다.");
		}

		if (externalMemberId == null || !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {

			throw new IllegalArgumentException("외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다.");
		}

		if (grantRef == null) {
			throw new IllegalArgumentException("보험금 수령 동의 참조값이 필요합니다.");
		}

		String normalized = UUID.fromString(grantRef).toString();

		if (!normalized.equalsIgnoreCase(grantRef)) {
			throw new IllegalArgumentException("수령 동의 참조값은 UUID 형식이어야 합니다.");
		}

		grantRef = normalized;
	}

	// 기존 Java 호출부는 최초 시도 번호를 사용한다.
	public ClaimPayoutRequest(long payoutId, String externalMemberId, String grantRef, long amount) {
		this(payoutId, externalMemberId, grantRef, amount, 1L);
	}

	public String businessReference() {
		// 시도가 바뀌어도 같은 지급 건의 중복 지급은 허용하지 않는다.
		return "claim-payout:" + payoutId;
	}

	@Override
	public String toString() {
		return "ClaimPayoutRequest[REDACTED]";
	}
}