package com.wonday.insurance.member;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
class AdminCustomerQueryException extends RuntimeException {
	private final HttpStatus status;
	private final String code;
	AdminCustomerQueryException(HttpStatus status, String code, String message) { super(message); this.status=status; this.code=code; }
	static AdminCustomerQueryException invalidQuery() { return new AdminCustomerQueryException(HttpStatus.BAD_REQUEST,"INVALID_CUSTOMER_QUERY","Invalid customer query"); }
	static AdminCustomerQueryException notFound() { return new AdminCustomerQueryException(HttpStatus.NOT_FOUND,"CUSTOMER_NOT_FOUND","Customer not found"); }
}
