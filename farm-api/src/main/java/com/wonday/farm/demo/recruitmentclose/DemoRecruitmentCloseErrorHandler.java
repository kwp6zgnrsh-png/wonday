package com.wonday.farm.demo.recruitmentclose;

import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.insurance.exception.InsuranceApiException;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.exception.WorkSelectionException;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@Profile("farm-demo")
@RestControllerAdvice(assignableTypes = DemoRecruitmentCloseApi.class)
public class DemoRecruitmentCloseErrorHandler {
    @ExceptionHandler(RecruitmentCloseException.class)
    ResponseEntity<Error> expected(RecruitmentCloseException exception) { return error(exception.status(), exception.code(), exception.getMessage()); }
    @ExceptionHandler(WorkCancellationAllException.class)
    ResponseEntity<Error> fixture(WorkCancellationAllException exception) { return error(exception.status(), exception.code(), exception.getMessage()); }
    @ExceptionHandler(WorkSelectionException.class)
    ResponseEntity<Error> selection(WorkSelectionException exception) { return error(exception.status(), exception.code(), exception.getMessage()); }
    @ExceptionHandler(InsuranceApiException.class)
    ResponseEntity<Error> recording(InsuranceApiException exception) { return error(exception.status(), exception.code(), exception.getMessage()); }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Error> denied() {
        return error(HttpStatus.FORBIDDEN, "EMPLOYER_ROLE_REQUIRED", "고용주 본인 계정으로 모집 마감 시연을 확인해 주세요.");
    }
    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    ResponseEntity<Error> unavailable() {
        return error(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE", "시연 데이터를 처리할 수 없습니다.");
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<Error> unexpected() { return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "서버 내부 오류가 발생했습니다."); }
    private ResponseEntity<Error> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new Error(code, message));
    }
    record Error(String code, String message) {}
}
