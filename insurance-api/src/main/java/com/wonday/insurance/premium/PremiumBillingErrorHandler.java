package com.wonday.insurance.premium;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/* kwp6zgnrsh */
@RestControllerAdvice(basePackages = {"com.wonday.insurance.contract", "com.wonday.insurance.premium"})
class PremiumBillingErrorHandler {

	@ExceptionHandler(PremiumBillingException.class)
	ResponseEntity<ApiError> billingFailed(PremiumBillingException exception) {
		return ResponseEntity.status(exception.getStatus())
			.cacheControl(CacheControl.noStore())
			.body(new ApiError(exception.getCode(), exception.getMessage()));
	}

	/* kwp6zgnrsh */
	record ApiError(String code, String message) {
	}
}