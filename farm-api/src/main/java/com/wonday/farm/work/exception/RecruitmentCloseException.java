package com.wonday.farm.work.exception;

import org.springframework.http.HttpStatus;

public class RecruitmentCloseException extends RuntimeException {
    private final HttpStatus status;
    private final String code;

    public RecruitmentCloseException(HttpStatus status, String code, String message) {
        super(message); this.status = status; this.code = code;
    }
    public HttpStatus status() { return status; }
    public String code() { return code; }
    public static RecruitmentCloseException invalid() {
        return new RecruitmentCloseException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST",
            "양수인 공고·일정 ID, UUID v4 요청 키와 올바른 명단 확인값을 입력해 주세요.");
    }
    public static RecruitmentCloseException missing(String code, String message) {
        return new RecruitmentCloseException(HttpStatus.NOT_FOUND, code, message);
    }
    public static RecruitmentCloseException conflict(String code, String message) {
        return new RecruitmentCloseException(HttpStatus.CONFLICT, code, message);
    }
    public static RecruitmentCloseException targetsChanged() {
        return conflict("TARGETS_CHANGED", "지원자 명단이 변경되었습니다. 최신 명단을 확인한 뒤 다시 마감해 주세요.");
    }
    public static RecruitmentCloseException unavailable() {
        return new RecruitmentCloseException(HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
            "일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요.");
    }
}
