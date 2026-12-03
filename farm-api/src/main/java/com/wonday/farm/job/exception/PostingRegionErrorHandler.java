package com.wonday.farm.job.exception;

import com.wonday.farm.job.api.PostingRegionApi;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.security.access.AccessDeniedException;

@RestControllerAdvice(assignableTypes = PostingRegionApi.class)
public class PostingRegionErrorHandler {
    record Error(String code, String message, String field) {}
    @ExceptionHandler(WorkerJobPostingException.class)
    ResponseEntity<Error> domain(WorkerJobPostingException e) { return ResponseEntity.status(e.status()).body(new Error(e.code(), e.getMessage(), e.field())); }
    @ExceptionHandler(JobPostingException.class)
    ResponseEntity<Error> invalid(JobPostingException e) { return ResponseEntity.badRequest().body(new Error(e.code(), e.getMessage(), e.field())); }
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    ResponseEntity<Error> invalidJson() { return ResponseEntity.badRequest().body(new Error("INVALID_SEARCH_REGION", "지역과 확인 여부·버전을 확인해 주세요.", null)); }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Error> forbidden() { return ResponseEntity.status(403).body(new Error("EMPLOYER_ROLE_REQUIRED", "고용주 계정으로 확인해 주세요.", null)); }
}
