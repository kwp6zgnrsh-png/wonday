-- 관리자가 결과 대기 중인 계산 작업을 종료한 근거를 보관한다.
-- cancelled_at과 completed_at은 UTC 기준이다.

ALTER TABLE ai_analysis_job
    ADD COLUMN cancelled_by_member_id BIGINT NULL,
    ADD COLUMN cancellation_reason VARCHAR(500) NULL,
    ADD COLUMN cancelled_at DATETIME(6) NULL,

    ADD CONSTRAINT fk_analysis_cancelled_by_member
        FOREIGN KEY (cancelled_by_member_id)
            REFERENCES member (id),

    ADD CONSTRAINT ck_analysis_cancellation
        CHECK (
            (
                status <> 'CANCELLED'
                    AND cancelled_by_member_id IS NULL
                    AND cancellation_reason IS NULL
                    AND cancelled_at IS NULL
                )
            OR
            (
                status = 'CANCELLED'

                AND request_id IS NOT NULL
                AND assessment_id IS NULL

                AND cancelled_by_member_id IS NOT NULL

                AND cancellation_reason IS NOT NULL
                AND CHAR_LENGTH(TRIM(cancellation_reason)) > 0

                AND cancelled_at IS NOT NULL
                AND cancelled_at >= requested_at

                AND completed_at IS NOT NULL
                AND completed_at = cancelled_at

                AND error_code IS NOT NULL
                AND error_code = 'ADMIN_CANCELLED'
                )
        );