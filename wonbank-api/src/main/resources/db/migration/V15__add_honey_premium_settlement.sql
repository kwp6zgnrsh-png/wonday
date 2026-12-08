ALTER TABLE premium_payment_control
    ADD COLUMN honey_amount BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_premium_control_honey CHECK (honey_amount >= 0 AND honey_amount <= amount);

ALTER TABLE bank_transaction
    ADD COLUMN honey_amount BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN honey_funding_account_id BIGINT NULL,
    ADD CONSTRAINT fk_transaction_honey_funding FOREIGN KEY (honey_funding_account_id, currency)
        REFERENCES bank_account (id, currency),
    ADD CONSTRAINT ck_transaction_honey CHECK (
        (honey_amount = 0 AND honey_funding_account_id IS NULL)
        OR (transaction_type = 'PREMIUM' AND client_service = 'INSURANCE'
            AND honey_amount > 0 AND honey_amount <= amount
            AND honey_funding_account_id IS NOT NULL
            AND honey_funding_account_id <> source_account_id
            AND honey_funding_account_id <> destination_account_id)
    );
