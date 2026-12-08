-- 꿀머니는 원뱅킹 고객별로 관리한다. 계좌 원화 잔액과 분리한다.
CREATE TABLE honey_wallet (
    customer_id BIGINT NOT NULL,
    balance BIGINT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (customer_id),
    CONSTRAINT fk_honey_wallet_customer FOREIGN KEY (customer_id) REFERENCES bank_customer (id),
    CONSTRAINT ck_honey_wallet_balance CHECK (balance >= 0),
    CONSTRAINT ck_honey_wallet_version CHECK (version >= 0)
);

-- 적립/사용의 업무 참조는 요청 UUID가 아닌 보상 건·납부 시도 등 고유한 업무 건을 사용한다.
-- 같은 업무를 재처리해도 같은 종류의 포인트 이력이 중복 생성되지 않는다.
CREATE TABLE honey_entry (
    id BIGINT NOT NULL AUTO_INCREMENT,
    entry_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    entry_type VARCHAR(24) NOT NULL,
    business_ref VARCHAR(160) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    amount_signed BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_honey_entry_ref (entry_ref),
    UNIQUE KEY uq_honey_entry_business (customer_id, entry_type, business_ref),
    KEY ix_honey_entry_customer_id (customer_id, id),
    CONSTRAINT fk_honey_entry_wallet FOREIGN KEY (customer_id) REFERENCES honey_wallet (customer_id),
    CONSTRAINT ck_honey_entry_type CHECK (entry_type IN ('REWARD', 'PREMIUM_PAYMENT', 'REFUND')),
    CONSTRAINT ck_honey_entry_amount CHECK (
        (entry_type IN ('REWARD', 'REFUND') AND amount_signed > 0)
        OR (entry_type = 'PREMIUM_PAYMENT' AND amount_signed < 0)
    ),
    CONSTRAINT ck_honey_entry_balance CHECK (balance_after >= 0)
);
