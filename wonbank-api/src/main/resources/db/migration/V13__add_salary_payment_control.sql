-- 근로배정별로 현재 허용하는 급여 지급 시도를 관리한다.
-- work_assignment_id는 농업 서버의 외부 업무 ID다.
-- 모든 DATETIME은 UTC 기준이다.

CREATE TABLE salary_payment_control (
    id BIGINT NOT NULL AUTO_INCREMENT,

    work_assignment_id BIGINT NOT NULL,

    employer_external_member_id VARCHAR(100)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    worker_external_member_id VARCHAR(100)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    amount BIGINT NOT NULL,

    attempt_number BIGINT NOT NULL DEFAULT 1,

-- 현재 시도에서 사용하는 출금·수령 동의.
-- 이전 시도를 차단한 직후에는 둘 다 NULL이다.
    employer_grant_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    worker_grant_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uq_salary_payment_control_assignment
        UNIQUE (work_assignment_id),

    CONSTRAINT ck_salary_payment_control_assignment
        CHECK (work_assignment_id > 0),

    CONSTRAINT ck_salary_payment_control_members
        CHECK (
            CHAR_LENGTH(employer_external_member_id) > 0
                AND CHAR_LENGTH(worker_external_member_id) > 0
                AND employer_external_member_id <> worker_external_member_id
            ),

    CONSTRAINT ck_salary_payment_control_amount
        CHECK (amount > 0),

    CONSTRAINT ck_salary_payment_control_attempt
        CHECK (attempt_number > 0),

    CONSTRAINT ck_salary_payment_control_grant_pair
        CHECK (
            (
                employer_grant_ref IS NULL
                    AND worker_grant_ref IS NULL
                )
                OR
            (
                employer_grant_ref IS NOT NULL
                    AND worker_grant_ref IS NOT NULL
                    AND employer_grant_ref <> worker_grant_ref
                )
            ),

    CONSTRAINT ck_salary_payment_control_version
        CHECK (version >= 0),

    CONSTRAINT ck_salary_payment_control_time
        CHECK (updated_at >= created_at)

) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;