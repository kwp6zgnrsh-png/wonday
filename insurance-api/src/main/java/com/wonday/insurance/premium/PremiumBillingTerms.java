package com.wonday.insurance.premium;

/* kwp6zgnrsh */
record PremiumBillingTerms(
	long annualAmount,
	int installmentCount,
	int regularCount,
	long regularAmount,
	long finalAmount
) {

	PremiumBillingTerms {
		if (annualAmount <= 0
			|| installmentCount != 12
			|| regularCount != 11
			|| regularAmount <= 0
			|| finalAmount <= 0) {
			throw new IllegalArgumentException(
				"유효한 연 보험료와 12회 분납 조건이 필요합니다."
			);
		}

		long total;

		try {
			total = Math.addExact(
				Math.multiplyExact(regularAmount, (long)regularCount),
				finalAmount
			);
		} catch (ArithmeticException exception) {
			throw new IllegalArgumentException(
				"보험료 합계가 허용 범위를 초과합니다."
			);
		}

		if (total != annualAmount) {
			throw new IllegalArgumentException(
				"분납 금액 합계가 연 보험료와 일치하지 않습니다."
			);
		}
	}
}