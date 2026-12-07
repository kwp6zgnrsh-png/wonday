package com.wonday.wonbankapi.salary.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/* kwp6zgnrsh */
public class SalaryPaymentAttemptBlockedException
	extends ResponseStatusException {

	public SalaryPaymentAttemptBlockedException() {
		super(
			HttpStatus.CONFLICT,
			"이미 차단된 급여 지급 시도입니다."
		);
	}
}