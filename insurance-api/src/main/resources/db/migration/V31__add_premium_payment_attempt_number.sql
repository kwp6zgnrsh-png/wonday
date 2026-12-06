-- 기존 청구와 진행 중 요청은 최초 출금 시도인 1번으로 취급한다.
ALTER TABLE premium_bill
    ADD COLUMN payment_attempt_number BIGINT NOT NULL DEFAULT 1
        AFTER requested_at,

    ADD CONSTRAINT ck_premium_bill_payment_attempt
        CHECK (payment_attempt_number > 0);