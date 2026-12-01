package com.wonday.insurance.member;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes=AdminCustomerApi.class)
class AdminCustomerErrorHandler {
	@ExceptionHandler(AdminCustomerQueryException.class)
	ResponseEntity<Error> failed(AdminCustomerQueryException error) {
		return ResponseEntity.status(error.getStatus()).cacheControl(CacheControl.noStore()).body(new Error(error.getCode(),error.getMessage()));
	}
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<Error> invalidQuery() { return failed(AdminCustomerQueryException.invalidQuery()); }
	record Error(String code,String message) {}
}
