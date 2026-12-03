package com.wonday.wonbankapi.insurer.dto;

public record InsurerVerificationAccountResponse(
	String customerRef,
	String accountRef,
	String bankCode,
	String lastFour,
	boolean accountCreated
) {
}