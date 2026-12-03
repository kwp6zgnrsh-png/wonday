package com.wonday.wonbankapi.transfer.dto;

import java.util.UUID;

import com.wonday.wonbankapi.funding.dto.deserializer.StrictLongDeserializer;

import tools.jackson.databind.annotation.JsonDeserialize;

public record TransferRequest(String transferRef, String sourceAccountRef, String destinationBankCode,
							  String destinationAccountNumber,

							  @JsonDeserialize(using = StrictLongDeserializer.class) long amount) {

	public TransferRequest {
		transferRef = normalizeUuid(transferRef, "이체 참조값");

		sourceAccountRef = normalizeUuid(sourceAccountRef, "출금 계좌 참조값");

		if (destinationBankCode == null || !destinationBankCode.matches("[0-9]{3}")) {
			throw new IllegalArgumentException("입금 은행 코드는 숫자 3자리여야 합니다.");
		}

		if (destinationAccountNumber == null || !destinationAccountNumber.matches(
			"(?:[0-9]{13}|[0-9]{4}-[0-9]{3}-[0-9]{6})")) {
			throw new IllegalArgumentException("입금 계좌번호 형식을 확인해 주세요.");
		}

		destinationAccountNumber = destinationAccountNumber.replace("-", "");

		if (amount <= 0) {
			throw new IllegalArgumentException("이체 금액은 0보다 커야 합니다.");
		}
	}

	private static String normalizeUuid(String value, String fieldName) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException(fieldName + "이 필요합니다.");
		}

		String canonical = UUID.fromString(value).toString();

		if (!canonical.equalsIgnoreCase(value)) {
			throw new IllegalArgumentException(fieldName + "은 UUID 형식이어야 합니다.");
		}

		return canonical;
	}

	@Override
	public String toString() {
		return "TransferRequest[REDACTED]";
	}
}