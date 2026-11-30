-- V1~V14와 기존 지원·근무·취소 데이터는 수정하지 않는다.
-- 일반 마감이 실제로 일어난 경우에만 생성하는 불변 이력이다.
CREATE TABLE recruitment_closure (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    employer_id BIGINT NOT NULL,
    job_posting_id BIGINT NOT NULL,
    work_schedule_id BIGINT NOT NULL,
    previous_status VARCHAR(32) NOT NULL,
    closed_at_utc DATETIME(6) NOT NULL,
    confirmed_count BIGINT NOT NULL,
    not_selected_count BIGINT NOT NULL,
    CONSTRAINT ck_recruitment_closure_previous_status
        CHECK (BINARY previous_status IN (BINARY 'OPEN', BINARY 'PAUSED')),
    CONSTRAINT ck_recruitment_closure_counts CHECK (confirmed_count >= 0 AND not_selected_count >= 0),
    INDEX ix_recruitment_closure_schedule (work_schedule_id, id),
    FOREIGN KEY (employer_id) REFERENCES member (id),
    FOREIGN KEY (job_posting_id) REFERENCES job_posting (id),
    FOREIGN KEY (work_schedule_id) REFERENCES work_schedule (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 현재 CLOSED 상태를 만든 일반 마감만 연결한다. 기존 CLOSED의 원인을 추측해 채우지 않는다.
ALTER TABLE work_schedule
    ADD COLUMN recruitment_closure_id BIGINT NULL,
    ADD CONSTRAINT fk_schedule_recruitment_closure FOREIGN KEY (recruitment_closure_id) REFERENCES recruitment_closure (id);

-- 과거 회차가 되어도 어떤 마감으로 미선정됐는지 연결을 보존한다.
ALTER TABLE application
    ADD COLUMN recruitment_closure_id BIGINT NULL,
    DROP CHECK ck_application_not_selected_reason,
    ADD CONSTRAINT ck_application_not_selected_reason
        CHECK (not_selected_reason_code IS NULL OR
               (BINARY status = BINARY 'NOT_SELECTED' AND
                BINARY not_selected_reason_code IN (BINARY 'WORK_CANCELLED', BINARY 'RECRUITMENT_CLOSED'))),
    ADD CONSTRAINT ck_application_recruitment_closure
        CHECK ((recruitment_closure_id IS NULL AND
                (not_selected_reason_code IS NULL OR BINARY not_selected_reason_code <> BINARY 'RECRUITMENT_CLOSED'))
               OR
               (recruitment_closure_id IS NOT NULL AND not_selected_reason_code IS NOT NULL AND
                BINARY not_selected_reason_code = BINARY 'RECRUITMENT_CLOSED')),
    ADD CONSTRAINT fk_application_recruitment_closure FOREIGN KEY (recruitment_closure_id) REFERENCES recruitment_closure (id);

-- 첫 요청부터 고용주별 성공 키를 직렬화한다. 실패 결과·자동 만료는 없다.
CREATE TABLE recruitment_close_request_lock (
    employer_id BIGINT NOT NULL PRIMARY KEY,
    FOREIGN KEY (employer_id) REFERENCES member (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE recruitment_close_receipt (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    employer_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    job_posting_id BIGINT NOT NULL,
    work_schedule_id BIGINT NOT NULL,
    closure_id BIGINT NULL,
    request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    response_payload LONGTEXT NOT NULL,
    created_at_utc DATETIME(6) NOT NULL,
    UNIQUE KEY uq_recruitment_close_employer_key (employer_id, request_key),
    FOREIGN KEY (employer_id) REFERENCES member (id),
    FOREIGN KEY (job_posting_id) REFERENCES job_posting (id),
    FOREIGN KEY (work_schedule_id) REFERENCES work_schedule (id),
    FOREIGN KEY (closure_id) REFERENCES recruitment_closure (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
