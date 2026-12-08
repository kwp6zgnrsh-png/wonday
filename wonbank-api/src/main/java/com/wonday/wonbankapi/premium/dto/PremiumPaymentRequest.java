package com.wonday.wonbankapi.premium.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;
import com.wonday.wonbankapi.premium.dto.deserializer.PremiumHoneyAmountDeserializer;
import com.wonday.wonbankapi.premium.dto.deserializer.PremiumPaymentAttemptNumberDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record PremiumPaymentRequest(
	@JsonDeserialize(using = StrictLongDeserializer.class)
	long contractId,

	@JsonDeserialize(using = StrictLongDeserializer.class)
	long installmentNumber,

	String externalMemberId,

	String grantRef,

	@JsonDeserialize(using = StrictLongDeserializer.class)
	long amount,

	@JsonDeserialize(using = PremiumPaymentAttemptNumberDeserializer.class)
	long attemptNumber,

	@JsonDeserialize(using = PremiumHoneyAmountDeserializer.class)
	long honeyAmount
) {

	public PremiumPaymentRequest {
		if (contractId <= 0) {
			throw new IllegalArgumentException(
				"보험 계약 ID는 양수여야 합니다."
			);
		}

		if (installmentNumber <= 0) {
			throw new IllegalArgumentException(
				"납부 회차는 양수여야 합니다."
			);
		}

		if (externalMemberId == null
			|| !externalMemberId.matches("[\\x21-\\x7E]{1,100}")) {
			throw new IllegalArgumentException(
				"외부 회원 ID는 공백 없는 ASCII 문자 1~100자여야 합니다."
			);
		}

		if (grantRef == null || grantRef.isBlank()) {
			throw new IllegalArgumentException(
				"보험료 출금 동의 참조값이 필요합니다."
			);
		}

		String canonicalGrantRef = UUID.fromString(grantRef).toString();

		if (!canonicalGrantRef.equalsIgnoreCase(grantRef)) {
			throw new IllegalArgumentException(
				"동의 참조값은 UUID 형식이어야 합니다."
			);
		}

		grantRef = canonicalGrantRef;

		if (amount <= 0) {
			throw new IllegalArgumentException(
				"보험료는 0보다 커야 합니다."
			);
		}

		if (honeyAmount < 0 || honeyAmount > amount) {
			throw new IllegalArgumentException("사용 꿀머니는 0 이상 보험료 이하여야 합니다.");
		}

		if (attemptNumber <= 0) {
			throw new IllegalArgumentException(
				"출금 시도 번호는 양수여야 합니다."
			);
		}
	}

	// 기존 Java 호출부와 테스트의 생성 방식을 유지한다.
	public PremiumPaymentRequest(
		long contractId,
		long installmentNumber,
		String externalMemberId,
		String grantRef,
		long amount
	) {
		this(
			contractId,
			installmentNumber,
			externalMemberId,
			grantRef,
			amount,
			1L
		);
	}

	// 기존 시도 번호 지정 호출은 현금 전액 납부다.
	public PremiumPaymentRequest(long contractId, long installmentNumber, String externalMemberId,
		String grantRef, long amount, long attemptNumber) {
		this(contractId, installmentNumber, externalMemberId, grantRef, amount, attemptNumber, 0L);
	}

	public long cashAmount() {
		return amount - honeyAmount;
	}

	public String businessReference() {
		// 시도가 달라도 같은 계약·회차의 중복 납부는 허용하지 않는다.
		return "premium:" + contractId + ":" + installmentNumber;
	}

	@Override
	public String toString() {
		return "PremiumPaymentRequest[REDACTED]";
	}
}