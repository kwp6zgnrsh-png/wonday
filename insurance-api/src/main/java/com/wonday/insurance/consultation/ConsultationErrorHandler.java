package com.wonday.insurance.consultation;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = ConsultationApi.class)
class ConsultationErrorHandler {
    record Error(String code, String message) {}
    @ExceptionHandler(ConsultationException.class)
    ResponseEntity<Error> handle(ConsultationException exception) {
        return ResponseEntity.status(exception.status()).cacheControl(CacheControl.noStore())
            .body(new Error(exception.code(), exception.getMessage()));
    }
}
