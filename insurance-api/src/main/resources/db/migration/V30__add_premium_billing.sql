    -- 직접 납부와 자동 출금이 공통으로 사용하는 보험료 청구 정보.
    -- 납부 예정일은 GMT+9로 계산한 뒤 UTC로 저장한다.
    -- 모든 DATETIME은 UTC 기준이다.

    CREATE TABLE premium_bill (
    id BIGINT NOT NULL AUTO_INCREMENT,

    contract_id BIGINT NOT NULL,
    installment_number INT NOT NULL,

    amount BIGINT NOT NULL,

    currency VARCHAR(3)
    CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'KRW',

    due_at DATETIME(6) NOT NULL,

    status VARCHAR(16)
    CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'READY',

    -- 원뱅킹에 보내는 요청의 스냅샷.
    -- 응답 불명 상태에서는 이 값들을 변경하지 않는다.
    external_member_id VARCHAR(19)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    source_account_ref VARCHAR(36)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    grant_ref VARCHAR(36)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    requested_at DATETIME(6) NULL,

    -- 수납 성공 결과.
    transaction_ref VARCHAR(36)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    insurer_account_ref VARCHAR(36)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    completed_at DATETIME(6) NULL,

    -- 실패 재시도와 응답 불명 복구의 실행 일정.
    next_attempt_at DATETIME(6) NULL,
    last_error_code VARCHAR(64) NULL,

    -- 여러 서버에서 같은 청구를 동시에 실행하지 않기 위한 선점 정보.
    lease_token VARCHAR(36)
    CHARACTER SET ascii COLLATE ascii_bin NULL,

    lease_until DATETIME(6) NULL,

    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uq_premium_bill_installment
    UNIQUE (contract_id, installment_number),

    CONSTRAINT uq_premium_bill_transaction
    UNIQUE (transaction_ref),

    CONSTRAINT fk_premium_bill_contract
    FOREIGN KEY (contract_id)
    REFERENCES insurance_contract (id),

    CONSTRAINT ck_premium_bill_installment
    CHECK (installment_number BETWEEN 1 AND 12),

    CONSTRAINT ck_premium_bill_amount
    CHECK (amount > 0 AND currency = 'KRW'),

    CONSTRAINT ck_premium_bill_status
    CHECK (
    status IN ('READY', 'CONFIRMING', 'PAID', 'CANCELLED')
    ),

    CONSTRAINT ck_premium_bill_request_snapshot
    CHECK (
    (
      external_member_id IS NULL
          AND source_account_ref IS NULL
          AND grant_ref IS NULL
          AND requested_at IS NULL
      )
      OR
    (
      external_member_id IS NOT NULL
          AND source_account_ref IS NOT NULL
          AND grant_ref IS NOT NULL
          AND requested_at IS NOT NULL
      )
    ),

    CONSTRAINT ck_premium_bill_confirming
    CHECK (
    status <> 'CONFIRMING'
      OR requested_at IS NOT NULL
    ),

    CONSTRAINT ck_premium_bill_success
    CHECK (
    (
      status = 'PAID'
          AND requested_at IS NOT NULL
          AND transaction_ref IS NOT NULL
          AND insurer_account_ref IS NOT NULL
          AND completed_at IS NOT NULL
      )
      OR
    (
      status <> 'PAID'
          AND transaction_ref IS NULL
          AND insurer_account_ref IS NULL
          AND completed_at IS NULL
      )
    ),

    CONSTRAINT ck_premium_bill_lease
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
      )
    ),

    CONSTRAINT ck_premium_bill_updated_time
    CHECK (updated_at >= created_at),

    CONSTRAINT ck_premium_bill_version
    CHECK (version >= 0),

    INDEX ix_premium_bill_due (status, due_at, id),
    INDEX ix_premium_bill_retry (status, next_attempt_at, id),
    INDEX ix_premium_bill_lease (status, lease_until, id)

    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;


    -- 계약별 자동 납부 신청 상태.
    -- 계좌 출금 동의와 별개이며, 기본값은 자동 납부 미신청이다.

    CREATE TABLE premium_auto_payment (
    id BIGINT NOT NULL AUTO_INCREMENT,

    contract_id BIGINT NOT NULL,

    enabled BOOLEAN NOT NULL DEFAULT FALSE,

    enabled_at DATETIME(6) NULL,
    disabled_at DATETIME(6) NULL,

    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uq_premium_auto_payment_contract
      UNIQUE (contract_id),

    CONSTRAINT fk_premium_auto_payment_contract
      FOREIGN KEY (contract_id)
          REFERENCES insurance_contract (id),

    CONSTRAINT ck_premium_auto_payment_enabled
      CHECK (enabled IN (FALSE, TRUE)),

    CONSTRAINT ck_premium_auto_payment_enabled_time
      CHECK (
          enabled = FALSE
              OR (
              enabled_at IS NOT NULL
                  AND (
                  disabled_at IS NULL
                      OR enabled_at >= disabled_at
                  )
              )
          ),

    CONSTRAINT ck_premium_auto_payment_updated_time
      CHECK (updated_at >= created_at),

    CONSTRAINT ck_premium_auto_payment_version
      CHECK (version >= 0)

) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;