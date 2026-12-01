package com.wonday.insurance.contract;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
class AdminContractQueryException extends RuntimeException {
	private final HttpStatus status;
	private final String code;
	AdminContractQueryException(HttpStatus status, String code, String message) { super(message); this.status=status; this.code=code; }
	static AdminContractQueryException invalidQuery() { return new AdminContractQueryException(HttpStatus.BAD_REQUEST,"INVALID_CONTRACT_QUERY","Invalid contract query"); }
	static AdminContractQueryException notFound() { return new AdminContractQueryException(HttpStatus.NOT_FOUND,"CONTRACT_NOT_FOUND","Contract not found"); }
}
