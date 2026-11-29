-- 기존 회원·일정·지원·약정·변경·성공 기록은 보존한다.
-- 기존 미선정 사유는 추측하지 않으며 NULL로 남긴다.
ALTER TABLE application
    ADD COLUMN not_selected_reason_code VARCHAR(40) NULL,
    ADD CONSTRAINT ck_application_not_selected_reason
        CHECK (not_selected_reason_code IS NULL OR
               (BINARY status = BINARY 'NOT_SELECTED' AND BINARY not_selected_reason_code = BINARY 'WORK_CANCELLED'));

-- 다른 고용주가 같은 UUID를 사용해도 서로 다른 요청이다.
-- 성공 기록이 아직 없는 첫 요청도 같은 행을 잠가 직렬화한다.
CREATE TABLE work_cancellation_request_lock (
    employer_id BIGINT NOT NULL PRIMARY KEY,
    FOREIGN KEY (employer_id) REFERENCES member (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 개인별 취소·지원 상태·모집 마감과 같은 트랜잭션으로 성공 결과만 저장한다.
-- 실패 기록과 자동 만료는 없다. 많은 개인별 결과를 잘라내지 않도록 LONGTEXT를 사용한다.
CREATE TABLE work_cancellation_receipt (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    employer_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    job_posting_id BIGINT NOT NULL,
    work_schedule_id BIGINT NOT NULL,
    request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    response_payload LONGTEXT NOT NULL,
    created_at_utc DATETIME(6) NOT NULL,
    UNIQUE KEY uq_work_cancel_receipt_employer_key (employer_id, request_key),
    FOREIGN KEY (employer_id) REFERENCES member (id),
    FOREIGN KEY (job_posting_id) REFERENCES job_posting (id),
    FOREIGN KEY (work_schedule_id) REFERENCES work_schedule (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
