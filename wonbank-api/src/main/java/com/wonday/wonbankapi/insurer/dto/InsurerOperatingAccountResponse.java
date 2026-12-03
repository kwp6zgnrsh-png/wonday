package com.wonday.wonbankapi.insurer.dto;

public record InsurerOperatingAccountResponse(
	String customerRef,
	String accountRef,
	String bankCode,
	String lastFour,
	boolean accountCreated
) {
}