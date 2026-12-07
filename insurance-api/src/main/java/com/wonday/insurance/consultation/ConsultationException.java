package com.wonday.insurance.consultation;

import org.springframework.http.HttpStatus;

final class ConsultationException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    ConsultationException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
    HttpStatus status() { return status; }
    String code() { return code; }
    static ConsultationException unavailable() {
        return new ConsultationException(HttpStatus.SERVICE_UNAVAILABLE, "CONSULTATION_UNAVAILABLE",
            "상담 정보를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.");
    }
    static ConsultationException limit() {
        return new ConsultationException(HttpStatus.SERVICE_UNAVAILABLE, "CONSULTATION_LIMIT_REACHED",
            "한 번에 확인할 수 있는 범위를 넘었습니다. 청구 번호와 질문을 좁혀 다시 요청해 주세요.");
    }
}
