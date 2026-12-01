package com.wonday.insurance.contract;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes=AdminContractApi.class)
class AdminContractErrorHandler {
	@ExceptionHandler(AdminContractQueryException.class)
	ResponseEntity<Error> failed(AdminContractQueryException error) {
		return ResponseEntity.status(error.getStatus()).cacheControl(CacheControl.noStore()).body(new Error(error.getCode(),error.getMessage()));
	}
	@ExceptionHandler(MethodArgumentTypeMismatchException.class)
	ResponseEntity<Error> invalidQuery() { return failed(AdminContractQueryException.invalidQuery()); }
	record Error(String code,String message) {}
}
