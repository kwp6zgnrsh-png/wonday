package com.wonday.farm.change.exception;

import org.springframework.http.HttpStatus;

public class WorkCancellationAllException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public WorkCancellationAllException(HttpStatus status, String code, String message) {
        super(message); this.status = status; this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }

    public static WorkCancellationAllException invalid() {
        return new WorkCancellationAllException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
            "양수인 공고·일정 ID, UUID v4 요청 키, 명단 확인값과 올바른 사유를 입력해 주세요.");
    }

    public static WorkCancellationAllException missing(String code, String message) {
        return new WorkCancellationAllException(HttpStatus.NOT_FOUND, code, message);
    }

    public static WorkCancellationAllException conflict(String code, String message) {
        return new WorkCancellationAllException(HttpStatus.CONFLICT, code, message);
    }

    public static WorkCancellationAllException targetsChanged() {
        return conflict("WORK_CANCELLATION_TARGETS_CHANGED", "명단이 변경되었습니다. 최신 명단을 확인한 뒤 다시 요청해 주세요.");
    }

    public static WorkCancellationAllException unavailable() {
        return new WorkCancellationAllException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
            "일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
