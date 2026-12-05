-- 1. 워커는 점수를 반환한다.
-- 지급 금액 미확정을 임의의 0원으로 표현하지 않는다.
-- 기존에 저장된 금액은 변경하지 않는다.
ALTER TABLE risk_assessment
    MODIFY COLUMN calculated_amount BIGINT NULL;


-- 2. 평가 결과가 생성되기 전에 계산 요청을 저장할 수 있게 한다.
ALTER TABLE ai_analysis_job
    MODIFY COLUMN assessment_id BIGINT NULL,
    ADD COLUMN claim_case_id BIGINT NULL AFTER id,
    ADD COLUMN request_id VARCHAR(200)
        CHARACTER SET ascii COLLATE ascii_bin NULL AFTER claim_case_id,
    ADD COLUMN target_index VARCHAR(2)
        CHARACTER SET ascii COLLATE ascii_bin NULL AFTER model_version,
    ADD COLUMN request_payload_json JSON NULL,
    ADD COLUMN request_fingerprint CHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN result_payload_json JSON NULL,
    ADD COLUMN result_fingerprint CHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN result_received_at DATETIME(6) NULL;


-- 기존 작업은 연결된 평가에서 청구 ID를 가져온다.
-- 과거 요청 원본이나 요청 ID는 임의로 만들지 않는다.
UPDATE ai_analysis_job job
    JOIN risk_assessment assessment
    ON assessment.id = job.assessment_id
SET job.claim_case_id = assessment.claim_case_id;


ALTER TABLE ai_analysis_job
    MODIFY COLUMN claim_case_id BIGINT NOT NULL,

    ADD UNIQUE KEY uq_analysis_request_id (request_id),

    ADD KEY ix_analysis_claim_job (claim_case_id, id),

    ADD CONSTRAINT fk_analysis_job_claim
        FOREIGN KEY (claim_case_id)
        REFERENCES claim_case (id),

    -- 결과로 연결한 평가가 같은 청구의 평가인지 검사한다.
    ADD CONSTRAINT fk_analysis_job_assessment_claim
        FOREIGN KEY (assessment_id, claim_case_id)
        REFERENCES risk_assessment (id, claim_case_id),

    -- 기존 작업은 요청 메타데이터가 모두 없는 상태를 허용한다.
    -- 새 메시지 작업은 요청 식별값·원본·지문·대상 지수를 함께 저장한다.
    ADD CONSTRAINT ck_analysis_request_metadata
        CHECK (
            (
                request_id IS NULL
                AND target_index IS NULL
                AND request_payload_json IS NULL
                AND request_fingerprint IS NULL
            )
            OR
            (
                request_id IS NOT NULL
                AND CHAR_LENGTH(request_id) > 0
                AND target_index IS NOT NULL
                AND target_index IN ('R1', 'R2')
                AND request_payload_json IS NOT NULL
                AND JSON_TYPE(request_payload_json) = 'OBJECT'
                AND request_fingerprint IS NOT NULL
                AND request_fingerprint REGEXP '^[0-9a-f]{64}$'
            )
        ),

    -- 결과 원본·지문·수신 시각을 함께 저장한다.
    ADD CONSTRAINT ck_analysis_result_metadata
        CHECK (
            (
                result_payload_json IS NULL
                AND result_fingerprint IS NULL
                AND result_received_at IS NULL
            )
            OR
            (
                request_id IS NOT NULL
                AND result_payload_json IS NOT NULL
                AND JSON_TYPE(result_payload_json) = 'OBJECT'
                AND result_fingerprint IS NOT NULL
                AND result_fingerprint REGEXP '^[0-9a-f]{64}$'
                AND result_received_at IS NOT NULL
                AND result_received_at >= requested_at
            )
        );


-- 3. outbox의 발행 식별값과 작업 선점 정보를 추가한다.
ALTER TABLE outbox_event
    ADD COLUMN event_ref CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NULL AFTER id,
    ADD COLUMN lock_token CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN locked_until DATETIME(6) NULL,
    ADD COLUMN last_error_code VARCHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NULL;


-- 기존 이벤트에는 발행 추적용 UUID만 부여한다.
-- 기존 요청 본문과 처리 상태는 변경하지 않는다.
UPDATE outbox_event
SET event_ref = UUID()
WHERE event_ref IS NULL;


ALTER TABLE outbox_event
    MODIFY COLUMN event_ref CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    ADD UNIQUE KEY uq_analysis_outbox_event_ref (event_ref),

    ADD KEY ix_analysis_outbox_lease (
        publish_status,
        locked_until,
        id
    ),

    ADD CONSTRAINT ck_analysis_outbox_lease
        CHECK (
            (
                lock_token IS NULL
                AND locked_until IS NULL
            )
            OR
            (
                lock_token IS NOT NULL
                AND locked_until IS NOT NULL
                AND publish_status = 'PROCESSING'
                AND locked_until > created_at
            )
        );