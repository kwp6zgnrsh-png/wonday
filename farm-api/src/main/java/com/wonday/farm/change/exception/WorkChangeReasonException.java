package com.wonday.farm.change.exception;

import org.springframework.http.HttpStatus;

public class WorkChangeReasonException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public WorkChangeReasonException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() { return status; }
    public String code() { return code; }

    public static WorkChangeReasonException invalid() {
        return new WorkChangeReasonException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
            "양수인 근무 ID·문자열 변경 버전과 올바른 사유를 입력해 주세요.");
    }

    public static WorkChangeReasonException assignmentNotFound() {
        return new WorkChangeReasonException(HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND",
            "확정 근무를 찾을 수 없습니다.");
    }

    public static WorkChangeReasonException changeNotFound() {
        return new WorkChangeReasonException(HttpStatus.NOT_FOUND, "WORK_CHANGE_NOT_FOUND",
            "근무 변경 기록을 찾을 수 없습니다.");
    }

    public static WorkChangeReasonException versionConflict() {
        return new WorkChangeReasonException(HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_CONFLICT",
            "변경 기록이 수정되었습니다. 최신 내용을 확인한 뒤 다시 요청해 주세요.");
    }

    public static WorkChangeReasonException exhausted() {
        return new WorkChangeReasonException(HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_EXHAUSTED",
            "변경 버전을 더 증가시킬 수 없습니다. 관리자에게 문의해 주세요.");
    }

    public static WorkChangeReasonException unavailable() {
        return new WorkChangeReasonException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
            "일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
