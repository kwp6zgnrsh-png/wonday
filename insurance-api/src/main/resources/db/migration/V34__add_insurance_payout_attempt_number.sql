ALTER TABLE insurance_payout
    ADD COLUMN payment_attempt_number BIGINT NOT NULL DEFAULT 1,
    ADD CONSTRAINT ck_insurance_payout_attempt_number
        CHECK (payment_attempt_number > 0);