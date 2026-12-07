package com.wonday.farm.salary.payment.service;

import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;

/* kwp6zgnrsh */
public record SalaryPaymentPreparation(
	long paymentId,
	long paymentAttemptNumber,
	String leaseToken,
	boolean recovery,
	String employerAccountRef,
	String workerAccountRef,
	WonbankSalaryPaymentRequest request
) {

	@Override
	public String toString() {
		return "SalaryPaymentPreparation[REDACTED]";
	}
}