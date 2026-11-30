package com.wonday.farm.work.exception;

import com.wonday.farm.work.api.RecruitmentCloseApi;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionTimedOutException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice(assignableTypes = RecruitmentCloseApi.class)
public class RecruitmentCloseErrorHandler {
    @ExceptionHandler(RecruitmentCloseException.class)
    ResponseEntity<Error> expected(RecruitmentCloseException exception) {
        return error(exception.status(), exception.code(), exception.getMessage());
    }
    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Error> invalid() { return expected(RecruitmentCloseException.invalid()); }
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Error> mediaType() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_REQUEST", "application/json 형식으로 요청해 주세요.");
    }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Error> denied() {
        return error(HttpStatus.FORBIDDEN, "EMPLOYER_ROLE_REQUIRED", "고용주 본인 공고의 모집만 마감할 수 있습니다.");
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Error> conflict() {
        return error(HttpStatus.CONFLICT, "WORK_STATE_CONFLICT", "다른 변경과 충돌했습니다. 최신 명단을 확인해 주세요.");
    }
    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
        CannotCreateTransactionException.class, TransactionTimedOutException.class})
    ResponseEntity<Error> unavailable() { return expected(RecruitmentCloseException.unavailable()); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Error> unexpected() {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "서버 내부 오류가 발생했습니다.");
    }
    private ResponseEntity<Error> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Error(code, message));
    }
    record Error(String code, String message) {}
}
