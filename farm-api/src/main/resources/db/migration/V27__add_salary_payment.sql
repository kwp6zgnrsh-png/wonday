-- 근로배정 1건당 급여 지급 1건을 관리한다.
-- 금액은 근로배정에 확정된 일당을 사용한다.
-- 모든 DATETIME은 UTC 기준이며 API에서는 GMT+9로 표현한다.

CREATE TABLE salary_payment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,

    work_assignment_id BIGINT NOT NULL,
    employer_id BIGINT NOT NULL,
    worker_id BIGINT NOT NULL,

    amount BIGINT NOT NULL,

    currency CHAR(3)
           CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'KRW',

    status VARCHAR(16)
           CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL,

-- 근무 완료 당시의 근거.
    work_completed_at_utc DATETIME(6) NOT NULL,

-- 같은 지급 건에서 원뱅킹이 허용한 시도 번호.
    payment_attempt_number BIGINT NOT NULL DEFAULT 1,

-- 최초 지급 요청 시 고정하는 계좌·동의 정보.
    employer_account_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    worker_account_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    employer_grant_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    worker_grant_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    requested_at DATETIME(6) NULL,

-- 원뱅킹 지급 완료 결과.
    transaction_ref CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    paid_at DATETIME(6) NULL,

-- 결과 확인 또는 신규 지급 재예약 정보.
    next_attempt_at DATETIME(6) NULL,

    last_error_code VARCHAR(64)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

-- 복구 작업 선점 정보.
    lease_token CHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    lease_until DATETIME(6) NULL,

    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_salary_payment_assignment
        UNIQUE (work_assignment_id),

    CONSTRAINT uq_salary_payment_transaction
        UNIQUE (transaction_ref),

    CONSTRAINT fk_salary_payment_assignment
        FOREIGN KEY (work_assignment_id)
            REFERENCES work_assignment (id),

    CONSTRAINT fk_salary_payment_employer
        FOREIGN KEY (employer_id)
            REFERENCES member (id),

    CONSTRAINT fk_salary_payment_worker
        FOREIGN KEY (worker_id)
            REFERENCES member (id),

    CONSTRAINT ck_salary_payment_parties
        CHECK (employer_id <> worker_id),

    CONSTRAINT ck_salary_payment_amount
        CHECK (amount > 0),

    CONSTRAINT ck_salary_payment_currency
        CHECK (currency = 'KRW'),

    CONSTRAINT ck_salary_payment_status
        CHECK (status IN ('READY', 'CONFIRMING', 'PAID')),

    CONSTRAINT ck_salary_payment_attempt
        CHECK (payment_attempt_number > 0),

    CONSTRAINT ck_salary_payment_snapshot
        CHECK (
            (
                employer_account_ref IS NULL
                    AND worker_account_ref IS NULL
                    AND employer_grant_ref IS NULL
                    AND worker_grant_ref IS NULL
                    AND requested_at IS NULL
                )
                OR
            (
                employer_account_ref IS NOT NULL
                    AND worker_account_ref IS NOT NULL
                    AND employer_grant_ref IS NOT NULL
                    AND worker_grant_ref IS NOT NULL
                    AND requested_at IS NOT NULL
                )
            ),

    CONSTRAINT ck_salary_payment_request_state
        CHECK (
            (
                status = 'READY'
                    AND requested_at IS NULL
                )
                OR
            (
                status IN ('CONFIRMING', 'PAID')
                    AND requested_at IS NOT NULL
                )
            ),

    CONSTRAINT ck_salary_payment_different_accounts
        CHECK (
            employer_account_ref IS NULL
                OR employer_account_ref <> worker_account_ref
            ),

    CONSTRAINT ck_salary_payment_different_grants
        CHECK (
            employer_grant_ref IS NULL
                OR employer_grant_ref <> worker_grant_ref
            ),

    CONSTRAINT ck_salary_payment_result
        CHECK (
            (
                status = 'PAID'
                    AND transaction_ref IS NOT NULL
                    AND paid_at IS NOT NULL
                    AND next_attempt_at IS NULL
                    AND last_error_code IS NULL
                )
                OR
            (
                status <> 'PAID'
                    AND transaction_ref IS NULL
                    AND paid_at IS NULL
                )
            ),

    CONSTRAINT ck_salary_payment_lease
        CHECK (
            (
                lease_token IS NULL
                    AND lease_until IS NULL
                )
                OR
            (
                lease_token IS NOT NULL
                    AND lease_until IS NOT NULL
                    AND status = 'CONFIRMING'
                    AND lease_until > requested_at
                )
            ),

    CONSTRAINT ck_salary_payment_version
        CHECK (version >= 0),

    CONSTRAINT ck_salary_payment_time
        CHECK (updated_at >= created_at),

    INDEX ix_salary_payment_retry
        (status, next_attempt_at, id),

    INDEX ix_salary_payment_lease
        (status, lease_until, id),

    INDEX ix_salary_payment_employer
        (employer_id, id),

    INDEX ix_salary_payment_worker
        (worker_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;