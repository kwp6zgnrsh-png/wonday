    -- 보험금 지급 요청과 결과 확인에 필요한 정보를 저장한다.
    -- 모든 DATETIME은 UTC 기준이며 API에서는 GMT+9로 표현한다.

ALTER TABLE insurance_payout
    ADD COLUMN currency VARCHAR(3)
                            CHARACTER SET ascii COLLATE ascii_bin
                                                                  NOT NULL DEFAULT 'KRW',

    -- 최초 지급 요청 시 고정하고 결과 확인 중에는 변경하지 않는다.
    ADD COLUMN external_member_id VARCHAR(19)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    ADD COLUMN destination_account_ref VARCHAR(36)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    ADD COLUMN grant_ref VARCHAR(36)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    ADD COLUMN requested_at DATETIME(6) NULL,

    -- 원뱅킹 지급 성공 결과.
    ADD COLUMN transaction_ref VARCHAR(36)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    ADD COLUMN insurer_account_ref VARCHAR(36)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    -- 응답 불명 상태의 재확인 일정.
    ADD COLUMN next_attempt_at DATETIME(6) NULL,

    ADD COLUMN last_error_code VARCHAR(64)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    -- 여러 작업자가 같은 지급을 동시에 처리하지 않도록 선점한다.
    ADD COLUMN lease_token VARCHAR(36)
                            CHARACTER SET ascii COLLATE ascii_bin NULL,

    ADD COLUMN lease_until DATETIME(6) NULL,

    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,

    ADD CONSTRAINT uq_insurance_payout_transaction
        UNIQUE (transaction_ref),

    ADD CONSTRAINT ck_insurance_payout_currency
        CHECK (currency = 'KRW'),

    ADD CONSTRAINT ck_insurance_payout_version
        CHECK (version >= 0),

    ADD CONSTRAINT ck_insurance_payout_snapshot
        CHECK (
            (
                external_member_id IS NULL
                    AND destination_account_ref IS NULL
                    AND grant_ref IS NULL
                    AND requested_at IS NULL
                )
                OR
            (
                external_member_id IS NOT NULL
                    AND destination_account_ref IS NOT NULL
                    AND grant_ref IS NOT NULL
                    AND requested_at IS NOT NULL
                )
            ),

    ADD CONSTRAINT ck_insurance_payout_confirming
        CHECK (
            status <> 'CONFIRMING'
                OR requested_at IS NOT NULL
            ),

    ADD CONSTRAINT ck_insurance_payout_lease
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

    ADD CONSTRAINT ck_insurance_payout_bank_result
        CHECK (
            (
                transaction_ref IS NULL
                    AND insurer_account_ref IS NULL
                )
                OR
            (
                transaction_ref IS NOT NULL
                    AND insurer_account_ref IS NOT NULL
                    AND status = 'PAID'
                    AND requested_at IS NOT NULL
                    AND paid_at IS NOT NULL
                )
            ),

    ADD INDEX ix_insurance_payout_retry
        (status, next_attempt_at, id),

    ADD INDEX ix_insurance_payout_lease
        (status, lease_until, id);