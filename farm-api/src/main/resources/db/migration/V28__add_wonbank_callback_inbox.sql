-- 원뱅킹 거래 완료 콜백 수신함.
-- 모든 DATETIME은 UTC 기준이다.

CREATE TABLE wonbank_callback_inbox (
    id BIGINT NOT NULL AUTO_INCREMENT,

    event_ref VARCHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    transaction_ref VARCHAR(36)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    transaction_type VARCHAR(32)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    business_reference VARCHAR(100)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    payload JSON NOT NULL,

-- 검증·정규화한 이벤트 전체 내용의 SHA-256.
    payload_sha256 VARCHAR(64)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    status VARCHAR(16)
           CHARACTER SET ascii COLLATE ascii_bin
        NOT NULL DEFAULT 'PENDING',

    received_at DATETIME(6) NOT NULL,
    processed_at DATETIME(6) NULL,
    next_attempt_at DATETIME(6) NOT NULL,

    attempt_count BIGINT NOT NULL DEFAULT 0,

    last_error_code VARCHAR(64)
           CHARACTER SET ascii COLLATE ascii_bin NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uq_wonbank_callback_event
        UNIQUE (event_ref),

    CONSTRAINT ck_wonbank_callback_event_ref
        CHECK (
            event_ref REGEXP
            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
            ),

    CONSTRAINT ck_wonbank_callback_transaction_ref
        CHECK (
            transaction_ref REGEXP
            '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
            ),

    CONSTRAINT ck_wonbank_callback_type
        CHECK (
            transaction_type IN (
                                 'SALARY',
                                 'ONE_WON_VERIFICATION'
                )
            ),

    CONSTRAINT ck_wonbank_callback_hash
        CHECK (payload_sha256 REGEXP '^[0-9a-f]{64}$'),

    CONSTRAINT ck_wonbank_callback_status
        CHECK (status IN ('PENDING', 'PROCESSED')),

    CONSTRAINT ck_wonbank_callback_processed
        CHECK (
            (
                status = 'PENDING'
                    AND processed_at IS NULL
                )
                OR
            (
                status = 'PROCESSED'
                    AND processed_at IS NOT NULL
                    AND processed_at >= received_at
                )
            ),

    CONSTRAINT ck_wonbank_callback_attempt
        CHECK (attempt_count >= 0),

    CONSTRAINT ck_wonbank_callback_version
        CHECK (version >= 0),

    INDEX ix_wonbank_callback_pending
        (status, next_attempt_at, id),

    INDEX ix_wonbank_callback_transaction
        (transaction_ref)

) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;