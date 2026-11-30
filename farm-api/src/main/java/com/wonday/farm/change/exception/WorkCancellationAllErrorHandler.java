package com.wonday.farm.change.exception;

import com.wonday.farm.change.api.WorkCancellationAllApi;
import com.wonday.farm.insurance.exception.InsuranceApiException;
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

@RestControllerAdvice(assignableTypes = WorkCancellationAllApi.class)
public class WorkCancellationAllErrorHandler {
    @ExceptionHandler(WorkCancellationAllException.class)
    ResponseEntity<Error> expected(WorkCancellationAllException exception) {
        return error(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(InsuranceApiException.class)
    ResponseEntity<Error> time(InsuranceApiException exception) {
        return error(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Error> invalid() { return expected(WorkCancellationAllException.invalid()); }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Error> mediaType() {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "INVALID_REQUEST", "application/json 형식으로 요청해 주세요.");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Error> denied() {
        return error(HttpStatus.FORBIDDEN, "EMPLOYER_ROLE_REQUIRED", "고용주 본인 공고의 날짜 작업만 전체 취소할 수 있습니다.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Error> conflict() {
        return error(HttpStatus.CONFLICT, "WORK_STATE_CONFLICT", "다른 변경과 충돌했습니다. 최신 명단을 확인해 주세요.");
    }

    @ExceptionHandler({DataAccessResourceFailureException.class, TransientDataAccessException.class,
        CannotCreateTransactionException.class, TransactionTimedOutException.class})
    ResponseEntity<Error> unavailable() { return expected(WorkCancellationAllException.unavailable()); }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Error> unexpected() {
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "서버 내부 오류가 발생했습니다.");
    }

    private ResponseEntity<Error> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Error(code, message));
    }
    record Error(String code, String message) {}
}
