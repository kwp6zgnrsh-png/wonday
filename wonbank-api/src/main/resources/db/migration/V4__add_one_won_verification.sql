-- 기존 프로젝트 규칙에 따라 DATETIME(6)은 UTC로 저장한다.
-- API 응답과 사용자 화면에서는 +09:00으로 변환한다.

-- 1. 보험사 인증 전용 계좌 유형 추가
-- 계좌 자체는 기존 bank_account 테이블에서 관리한다.
ALTER TABLE bank_account
    DROP CHECK ck_bank_account_type,
    ADD CONSTRAINT ck_bank_account_type CHECK (
        account_type IN (
                 'CUSTOMER',
                 'INSURER_COLLECTION',
                 'INSURER_PAYOUT',
                 'REWARD_POOL',
                 'SYSTEM',
                 'INSURER_VERIFICATION'
            )
        );

-- 2. 거래에 입금자명과 1원 인증 거래 유형 추가
-- 기존 거래는 입금자명이 없으므로 NULL을 허용한다.
ALTER TABLE bank_transaction
    ADD COLUMN depositor_name VARCHAR(100) NULL,
    DROP CHECK ck_bank_transaction_type,
    ADD CONSTRAINT ck_bank_transaction_type CHECK (
        transaction_type IN (
                 'TRANSFER',
                 'SALARY',
                 'PREMIUM',
                 'CLAIM_PAYOUT',
                 'REWARD',
                 'REFUND',
                 'ONE_WON_VERIFICATION'
            )
        ),
    ADD CONSTRAINT ck_bank_transaction_depositor CHECK (
        depositor_name IS NULL
        OR CHAR_LENGTH(TRIM(depositor_name)) > 0
        ),
    ADD CONSTRAINT ck_bank_transaction_one_won CHECK (
        transaction_type <> 'ONE_WON_VERIFICATION'
            OR (
                amount = 1
                AND depositor_name IS NOT NULL
                AND CHAR_LENGTH(TRIM(depositor_name)) > 0
            )
        ),
    -- 인증 대상 계좌와 실제 입금 거래의 수취 계좌를 함께 검증한다.
    ADD UNIQUE KEY uq_bank_transaction_destination_client (
           id,
           destination_account_id,
           client_service
        );

-- 3. 1원 인증 요청 및 인증 결과
CREATE TABLE one_won_verification
(
    id  BIGINT  NOT NULL AUTO_INCREMENT,

    verification_ref    CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    -- 인증 생성 요청의 중복 처리 기록
    request_id  BIGINT  NOT NULL,

    client_service  VARCHAR(16)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    external_member_id VARCHAR(100)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    -- 회원 정보 대조로 확인한 원뱅킹 고객과 입금 대상 계좌
    customer_id BIGINT  NOT NULL,
    account_id  BIGINT  NOT NULL,

    -- 실제 1원 입금 거래
    transaction_id  BIGINT  NOT NULL,

    -- 인증번호 검증용 HMAC. 원문 번호는 이 컬럼에 저장하지 않는다.
    code_hmac   CHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    status  VARCHAR(16)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',

    failed_attempts    INT  NOT NULL DEFAULT 0,
    max_attempts       INT  NOT NULL DEFAULT 5,

    -- 인증 성공과 동시에 생성하거나 확인한 회원 연결
    link_id BIGINT  NULL,

    created_at  DATETIME(6) NOT NULL,
    expires_at  DATETIME(6) NOT NULL,
    verified_at DATETIME(6) NULL,

    version BIGINT  NOT NULL DEFAULT 0,

    -- 같은 서비스 회원의 대기 중 인증은 한 건만 허용한다.
    -- 만료된 PENDING 행은 서비스에서 EXPIRED로 전환해야 한다.
    pending_marker  TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'PENDING' THEN 1 ELSE NULL END
    ) STORED,

    PRIMARY KEY (id),

    UNIQUE KEY uq_one_won_verification_ref (verification_ref),
    UNIQUE KEY uq_one_won_verification_request (request_id),
    UNIQUE KEY uq_one_won_verification_transaction (transaction_id),

    UNIQUE KEY uq_one_won_verification_pending (
        client_service,
        external_member_id,
        pending_marker
    ),

    KEY ix_one_won_verification_expiry (status, expires_at, id),
    KEY ix_one_won_verification_customer (customer_id, id),
    KEY ix_one_won_verification_account (account_id, id),

    CONSTRAINT fk_one_won_verification_request
        FOREIGN KEY (request_id, client_service)
        REFERENCES idempotency_request (id, client_service),

    CONSTRAINT fk_one_won_verification_owner
        FOREIGN KEY (account_id, customer_id)
        REFERENCES bank_account (id, customer_id),

    CONSTRAINT fk_one_won_verification_transaction
        FOREIGN KEY (transaction_id, account_id, client_service)
        REFERENCES bank_transaction (
             id,
             destination_account_id,
             client_service
        ),

    CONSTRAINT fk_one_won_verification_link
        FOREIGN KEY (link_id, customer_id, client_service)
        REFERENCES external_member_link (id, customer_id, service_code),

    CONSTRAINT ck_one_won_verification_service CHECK (
        client_service IN ('FARM', 'INSURANCE')
    ),

    CONSTRAINT ck_one_won_verification_member CHECK (
        CHAR_LENGTH(TRIM(external_member_id)) > 0
    ),

    CONSTRAINT ck_one_won_verification_code CHECK (
        code_hmac REGEXP '^[0-9a-f]{64}$'
    ),

    CONSTRAINT ck_one_won_verification_status CHECK (
    status IN (
           'PENDING',
           'VERIFIED',
           'EXPIRED',
           'LOCKED',
           'CANCELLED'
        )
    ),

    CONSTRAINT ck_one_won_verification_attempts CHECK (
        max_attempts > 0
        AND failed_attempts >= 0
        AND (
            (status = 'LOCKED' AND failed_attempts = max_attempts)
            OR
            (status <> 'LOCKED' AND failed_attempts < max_attempts)
        )
    ),

    CONSTRAINT ck_one_won_verification_time CHECK (
        expires_at > created_at
    ),

    CONSTRAINT ck_one_won_verification_completion CHECK (
        (
        status = 'VERIFIED'
            AND link_id IS NOT NULL
            AND verified_at IS NOT NULL
            AND verified_at >= created_at
            AND verified_at < expires_at
        )
        OR
        (
        status <> 'VERIFIED'
            AND link_id IS NULL
            AND verified_at IS NULL
        )
    ),

    CONSTRAINT ck_one_won_verification_version CHECK (
        version >= 0
    )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;