    -- 보험료 회차별 출금 시도를 직렬화한다.
    -- 모든 DATETIME은 UTC 기준이다.
CREATE TABLE premium_payment_control (
    id BIGINT NOT NULL AUTO_INCREMENT,

    contract_id BIGINT NOT NULL,
    installment_number BIGINT NOT NULL,

    external_member_id VARCHAR(100)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    amount BIGINT NOT NULL,

    -- 현재 허용하는 출금 시도 번호.
    -- 이전 시도를 차단하면 증가시키며 이전 번호는 다시 허용하지 않는다.
    attempt_number BIGINT NOT NULL DEFAULT 1,

    -- 현재 시도에 연결된 동의.
    -- 다음 시도를 허용하되 아직 새 요청을 받지 않은 상태는 NULL이다.
    grant_ref CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NULL,

    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    CONSTRAINT uq_premium_payment_control_business
     UNIQUE (contract_id, installment_number),

    CONSTRAINT ck_premium_payment_control_contract
     CHECK (contract_id > 0),

    CONSTRAINT ck_premium_payment_control_installment
     CHECK (installment_number > 0),

    CONSTRAINT ck_premium_payment_control_amount
     CHECK (amount > 0),

    CONSTRAINT ck_premium_payment_control_attempt
     CHECK (attempt_number > 0),

    CONSTRAINT ck_premium_payment_control_version
     CHECK (version >= 0),

    CONSTRAINT ck_premium_payment_control_time
     CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;