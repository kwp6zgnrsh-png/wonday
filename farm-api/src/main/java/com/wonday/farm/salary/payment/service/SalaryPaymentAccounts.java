package com.wonday.farm.salary.payment.service;

/* kwp6zgnrsh */
public record SalaryPaymentAccounts(
	String employerAccountRef,
	String workerAccountRef,
	String employerGrantRef,
	String workerGrantRef
) {

	@Override
	public String toString() {
		return "SalaryPaymentAccounts[REDACTED]";
	}
}