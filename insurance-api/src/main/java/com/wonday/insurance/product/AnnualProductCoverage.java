package com.wonday.insurance.product;

import java.time.Period;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** 판매 버전의 명시된 기간만 신뢰한다. 기존 버전의 누락 값을 연간 보장으로 추정하지 않는다. */
@Component
@RequiredArgsConstructor
class AnnualProductCoverage {

	private final ObjectMapper json;

	boolean supports(ProductVersion version) {
		var rule = json.readTree(version.getWindowRule());
		return rule != null && rule.isObject() && rule.path("coveragePeriod").isString()
			&& "P1Y".equals(rule.path("coveragePeriod").stringValue());
	}

	Period period(ProductVersion version) {
		if (!supports(version)) throw new IllegalArgumentException("Only explicitly annual product versions are supported");
		return Period.ofYears(1);
	}
}
