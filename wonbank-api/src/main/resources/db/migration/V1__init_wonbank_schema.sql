-- MySQL 8.4 / InnoDB. 이 마이그레이션은 선택된 DB 안의 테이블만 생성한다.
-- DATETIME(6)은 UTC를 저장한다. 애플리케이션에서 UTC·마이크로초 정밀도로 전달한다.
-- 농업·보험의 외부 회원/업무 ID에는 다른 DB를 참조하는 FK를 만들지 않는다.

CREATE TABLE bank_customer (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    login_id VARCHAR(100) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    customer_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(100) NOT NULL,
    phone VARCHAR(32) NULL,
    nationality_type VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL,
    identity_type VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_bank_customer_ref (customer_ref),
    UNIQUE KEY uq_bank_customer_login (login_id),
    CONSTRAINT ck_bank_customer_type CHECK (customer_type IN ('INDIVIDUAL', 'CORPORATE', 'SYSTEM')),
    CONSTRAINT ck_bank_customer_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT ck_bank_customer_nationality CHECK (nationality_type IS NULL OR nationality_type IN ('DOMESTIC', 'FOREIGN')),
    CONSTRAINT ck_bank_customer_identity_type CHECK (
        identity_type IS NULL OR identity_type IN ('RESIDENT_REGISTRATION_NUMBER', 'FOREIGN_REGISTRATION_NUMBER')
    ),
    CONSTRAINT ck_bank_customer_values CHECK (
        CHAR_LENGTH(TRIM(login_id)) > 0 AND CHAR_LENGTH(password_hash) > 0 AND CHAR_LENGTH(TRIM(name)) > 0
    ),
    CONSTRAINT ck_bank_customer_time CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE bank_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    account_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    bank_code CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    account_number_ciphertext VARCHAR(512) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    account_number_hmac CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    last_four VARCHAR(4) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    account_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'CUSTOMER',
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'KRW',
    balance BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'ACTIVE',
    version BIGINT NOT NULL DEFAULT 0,
    opened_at DATETIME(6) NOT NULL,
    closed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_bank_account_ref (account_ref),
    UNIQUE KEY uq_bank_account_number (bank_code, account_number_hmac),
    -- 아래 복합 키는 동의 소유자와 거래 통화를 FK로 검증하기 위한 참조 키다.
    UNIQUE KEY uq_bank_account_owner (id, customer_id),
    UNIQUE KEY uq_bank_account_currency (id, currency),
    UNIQUE KEY uq_bank_account_bank_code (id, bank_code),
    KEY ix_bank_account_customer (customer_id, status, id),
    CONSTRAINT fk_bank_account_customer FOREIGN KEY (customer_id) REFERENCES bank_customer (id),
    CONSTRAINT ck_bank_account_code CHECK (bank_code REGEXP '^[0-9]{3}$'),
    CONSTRAINT ck_bank_account_number CHECK (
        CHAR_LENGTH(account_number_ciphertext) > 0 AND account_number_hmac REGEXP '^[0-9a-f]{64}$'
        AND last_four REGEXP '^[0-9]{1,4}$'
    ),
    CONSTRAINT ck_bank_account_type CHECK (
        account_type IN ('CUSTOMER', 'INSURER_COLLECTION', 'INSURER_PAYOUT', 'REWARD_POOL', 'SYSTEM')
    ),
    CONSTRAINT ck_bank_account_currency CHECK (currency = 'KRW'),
    CONSTRAINT ck_bank_account_amount CHECK (balance >= 0 AND version >= 0),
    CONSTRAINT ck_bank_account_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'CLOSED')),
    CONSTRAINT ck_bank_account_closed CHECK (
        (status = 'CLOSED' AND closed_at IS NOT NULL AND closed_at >= opened_at AND balance = 0)
        OR (status IN ('ACTIVE', 'SUSPENDED') AND closed_at IS NULL)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE external_member_link (
    id BIGINT NOT NULL AUTO_INCREMENT,
    customer_id BIGINT NOT NULL,
    service_code VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    external_member_id VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    linked_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NULL,
    -- 철회 이력은 보존하되 같은 외부 회원의 미철회 연결은 한 건만 허용한다.
    active_marker TINYINT GENERATED ALWAYS AS (CASE WHEN revoked_at IS NULL THEN 1 ELSE NULL END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_external_member_active (service_code, external_member_id, active_marker),
    UNIQUE KEY uq_external_member_owner (id, customer_id, service_code),
    KEY ix_external_member_customer (customer_id, service_code, revoked_at),
    CONSTRAINT fk_external_member_customer FOREIGN KEY (customer_id) REFERENCES bank_customer (id),
    CONSTRAINT ck_external_member_service CHECK (service_code IN ('FARM', 'INSURANCE')),
    CONSTRAINT ck_external_member_value CHECK (CHAR_LENGTH(TRIM(external_member_id)) > 0),
    CONSTRAINT ck_external_member_time CHECK (revoked_at IS NULL OR revoked_at >= linked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE account_access_grant (
    id BIGINT NOT NULL AUTO_INCREMENT,
    grant_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    link_id BIGINT NOT NULL,
    customer_id BIGINT NOT NULL,
    service_code VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    account_id BIGINT NOT NULL,
    scope VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    consent_version VARCHAR(64) NOT NULL,
    granted_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NULL,
    revoked_at DATETIME(6) NULL,
    active_marker TINYINT GENERATED ALWAYS AS (CASE WHEN revoked_at IS NULL THEN 1 ELSE NULL END) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uq_account_grant_ref (grant_ref),
    UNIQUE KEY uq_account_grant_active (link_id, account_id, scope, active_marker),
    UNIQUE KEY uq_account_grant_scope (id, account_id, service_code),
    KEY ix_account_grant_account (account_id, revoked_at),
    -- 연결된 은행 고객과 계좌 소유자가 달라지는 동의를 DB에서도 거절한다.
    CONSTRAINT fk_account_grant_link FOREIGN KEY (link_id, customer_id, service_code)
        REFERENCES external_member_link (id, customer_id, service_code),
    CONSTRAINT fk_account_grant_owner FOREIGN KEY (account_id, customer_id)
        REFERENCES bank_account (id, customer_id),
    CONSTRAINT ck_account_grant_scope CHECK (
        scope IN ('ACCOUNT_VERIFY', 'BALANCE_READ', 'TRANSACTION_READ', 'PREMIUM_PAYMENT', 'PAYOUT_RECEIVE', 'TRANSFER')
    ),
    CONSTRAINT ck_account_grant_consent CHECK (CHAR_LENGTH(TRIM(consent_version)) > 0),
    CONSTRAINT ck_account_grant_time CHECK (
        (expires_at IS NULL OR expires_at > granted_at) AND (revoked_at IS NULL OR revoked_at >= granted_at)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE bank_transaction (
    id BIGINT NOT NULL AUTO_INCREMENT,
    transaction_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    client_service VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    transaction_type VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    business_reference VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_account_id BIGINT NOT NULL,
    destination_account_id BIGINT NOT NULL,
    debit_grant_id BIGINT NULL,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'KRW',
    amount BIGINT NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'REQUESTED',
    failure_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    reversal_of_transaction_id BIGINT NULL,
    requested_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_bank_transaction_ref (transaction_ref),
    -- 요청 키를 바꿔도 같은 보험료/보험금/리워드 업무를 중복 실행할 수 없다.
    UNIQUE KEY uq_bank_transaction_business (client_service, transaction_type, business_reference),
    UNIQUE KEY uq_bank_transaction_currency (id, currency),
    UNIQUE KEY uq_bank_transaction_client (id, client_service),
    KEY ix_bank_transaction_pending (status, requested_at, id),
    KEY ix_bank_transaction_source (source_account_id, id),
    KEY ix_bank_transaction_destination (destination_account_id, id),
    CONSTRAINT fk_bank_transaction_source FOREIGN KEY (source_account_id, currency) REFERENCES bank_account (id, currency),
    CONSTRAINT fk_bank_transaction_destination FOREIGN KEY (destination_account_id, currency) REFERENCES bank_account (id, currency),
    CONSTRAINT fk_bank_transaction_grant FOREIGN KEY (debit_grant_id, source_account_id, client_service)
        REFERENCES account_access_grant (id, account_id, service_code),
    CONSTRAINT fk_bank_transaction_reversal FOREIGN KEY (reversal_of_transaction_id) REFERENCES bank_transaction (id),
    CONSTRAINT ck_bank_transaction_client CHECK (client_service IN ('WONBANK', 'FARM', 'INSURANCE')),
    CONSTRAINT ck_bank_transaction_type CHECK (transaction_type IN ('TRANSFER', 'SALARY', 'PREMIUM', 'CLAIM_PAYOUT', 'REWARD', 'REFUND')),
    CONSTRAINT ck_bank_transaction_reference CHECK (CHAR_LENGTH(TRIM(business_reference)) > 0),
    CONSTRAINT ck_bank_transaction_amount CHECK (amount > 0 AND source_account_id <> destination_account_id),
    CONSTRAINT ck_bank_transaction_currency CHECK (currency = 'KRW'),
    CONSTRAINT ck_bank_transaction_state CHECK (
        (status IN ('REQUESTED', 'PROCESSING') AND completed_at IS NULL AND failure_code IS NULL)
        OR (status = 'SUCCEEDED' AND completed_at IS NOT NULL AND failure_code IS NULL)
        OR (status = 'FAILED' AND completed_at IS NOT NULL AND failure_code IS NOT NULL AND CHAR_LENGTH(failure_code) > 0)
    ),
    CONSTRAINT ck_bank_transaction_time CHECK (completed_at IS NULL OR completed_at >= requested_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- 원장 기록은 성공 거래의 입출금을 보관한다. 애플리케이션은 UPDATE/DELETE 대신 반대 거래를 추가한다.
-- 두 기록의 합계 0, 거래 금액·출금/입금 계좌와의 일치, 잔액 반영의 원자성은 서비스 트랜잭션에서 보장한다.
CREATE TABLE bank_entry (
    id BIGINT NOT NULL AUTO_INCREMENT,
    transaction_id BIGINT NOT NULL,
    entry_no INT NOT NULL,
    account_id BIGINT NOT NULL,
    currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'KRW',
    amount_signed BIGINT NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_bank_entry_sequence (transaction_id, entry_no),
    KEY ix_bank_entry_account (account_id, id),
    CONSTRAINT fk_bank_entry_transaction FOREIGN KEY (transaction_id, currency) REFERENCES bank_transaction (id, currency),
    CONSTRAINT fk_bank_entry_account FOREIGN KEY (account_id, currency) REFERENCES bank_account (id, currency),
    CONSTRAINT ck_bank_entry_sequence CHECK (entry_no > 0),
    CONSTRAINT ck_bank_entry_amount CHECK (amount_signed <> 0 AND amount_signed >= -9223372036854775807)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE idempotency_request (
    id BIGINT NOT NULL AUTO_INCREMENT,
    client_service VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    operation VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_key VARCHAR(100) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    transaction_id BIGINT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PROCESSING',
    response_status SMALLINT NULL,
    response_payload JSON NULL,
    created_at DATETIME(6) NOT NULL,
    completed_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_idempotency_request_key (client_service, operation, request_key),
    UNIQUE KEY uq_idempotency_request_client (id, client_service),
    CONSTRAINT fk_idempotency_transaction FOREIGN KEY (transaction_id, client_service) REFERENCES bank_transaction (id, client_service),
    CONSTRAINT ck_idempotency_client CHECK (client_service IN ('WONBANK', 'FARM', 'INSURANCE')),
    CONSTRAINT ck_idempotency_values CHECK (
        CHAR_LENGTH(TRIM(operation)) > 0 AND CHAR_LENGTH(TRIM(request_key)) > 0
        AND request_fingerprint REGEXP '^[0-9a-f]{64}$'
    ),
    CONSTRAINT ck_idempotency_state CHECK (
        (status = 'PROCESSING' AND response_status IS NULL AND response_payload IS NULL AND completed_at IS NULL)
        OR (status = 'COMPLETED' AND response_status IS NOT NULL AND response_status BETWEEN 200 AND 599
            AND response_payload IS NOT NULL AND completed_at IS NOT NULL)
    ),
    CONSTRAINT ck_idempotency_time CHECK (completed_at IS NULL OR completed_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE account_verification (
    id BIGINT NOT NULL AUTO_INCREMENT,
    verification_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id BIGINT NOT NULL,
    client_service VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    grant_id BIGINT NULL,
    account_id BIGINT NULL,
    bank_code CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NULL,
    result VARCHAR(24) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    failure_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    checked_at DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_account_verification_ref (verification_ref),
    UNIQUE KEY uq_account_verification_request (request_id),
    KEY ix_account_verification_account (account_id, id),
    CONSTRAINT fk_account_verification_request FOREIGN KEY (request_id, client_service) REFERENCES idempotency_request (id, client_service),
    CONSTRAINT fk_account_verification_account FOREIGN KEY (account_id) REFERENCES bank_account (id),
    CONSTRAINT fk_account_verification_bank FOREIGN KEY (account_id, bank_code) REFERENCES bank_account (id, bank_code),
    CONSTRAINT fk_account_verification_grant FOREIGN KEY (grant_id, account_id, client_service)
        REFERENCES account_access_grant (id, account_id, service_code),
    CONSTRAINT ck_account_verification_result CHECK (
        result IN ('VERIFIED', 'NOT_FOUND', 'OWNER_MISMATCH', 'INACTIVE', 'NOT_AUTHORIZED', 'UNAVAILABLE')
    ),
    CONSTRAINT ck_account_verification_code CHECK (bank_code IS NULL OR bank_code REGEXP '^[0-9]{3}$'),
    CONSTRAINT ck_account_verification_success CHECK (
        result <> 'VERIFIED' OR (grant_id IS NOT NULL AND account_id IS NOT NULL AND bank_code IS NOT NULL AND failure_code IS NULL)
    ),
    CONSTRAINT ck_account_verification_failure CHECK (result <> 'UNAVAILABLE' OR (failure_code IS NOT NULL AND CHAR_LENGTH(failure_code) > 0)),
    CONSTRAINT ck_account_verification_grant CHECK (grant_id IS NULL OR account_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE outbox_event (
    id BIGINT NOT NULL AUTO_INCREMENT,
    event_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    transaction_id BIGINT NOT NULL,
    event_type VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload JSON NOT NULL,
    status VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'PENDING',
    attempt_count INT NOT NULL DEFAULT 0,
    next_attempt_at DATETIME(6) NOT NULL,
    lock_token CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    locked_until DATETIME(6) NULL,
    last_error_code VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL,
    occurred_at DATETIME(6) NOT NULL,
    published_at DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_outbox_event_ref (event_ref),
    UNIQUE KEY uq_outbox_transaction_type (transaction_id, event_type),
    KEY ix_outbox_pending (status, next_attempt_at, id),
    KEY ix_outbox_lease (status, locked_until, id),
    CONSTRAINT fk_outbox_transaction FOREIGN KEY (transaction_id) REFERENCES bank_transaction (id),
    CONSTRAINT ck_outbox_values CHECK (CHAR_LENGTH(TRIM(event_type)) > 0 AND attempt_count >= 0),
    CONSTRAINT ck_outbox_state CHECK (
        (status IN ('PENDING', 'FAILED') AND published_at IS NULL AND lock_token IS NULL AND locked_until IS NULL)
        OR (status = 'PROCESSING' AND published_at IS NULL AND lock_token IS NOT NULL AND locked_until IS NOT NULL)
        OR (status = 'PUBLISHED' AND published_at IS NOT NULL AND lock_token IS NULL AND locked_until IS NULL)
    ),
    CONSTRAINT ck_outbox_time CHECK (
        next_attempt_at >= occurred_at AND (published_at IS NULL OR published_at >= occurred_at)
        AND (locked_until IS NULL OR locked_until > occurred_at)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
