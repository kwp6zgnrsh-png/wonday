-- Amounts remain integer minor units: KRW = won, USD = cents.
-- Existing KRW balances and journal entries are not rescaled.
ALTER TABLE bank_account
    DROP CHECK ck_bank_account_currency,
    ADD CONSTRAINT ck_bank_account_currency CHECK (
        currency = 'KRW' OR (currency = 'USD' AND account_type = 'CUSTOMER')
    ),
    ADD COLUMN usd_owner BIGINT GENERATED ALWAYS AS (
        CASE WHEN currency = 'USD' AND status <> 'CLOSED' THEN customer_id ELSE NULL END
    ) STORED,
    ADD UNIQUE KEY uq_bank_account_usd_owner (usd_owner);

CREATE TABLE fx_quote (
    quote_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    customer_id BIGINT NOT NULL,
    source_account_id BIGINT NOT NULL,
    destination_account_id BIGINT NOT NULL,
    source_currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    destination_currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    debit_amount BIGINT NOT NULL,
    credit_amount BIGINT NOT NULL,
    krw_per_usd DECIMAL(24,8) NOT NULL,
    rate_date DATE NOT NULL,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    used_at DATETIME(6) NULL,
    PRIMARY KEY (quote_ref),
    KEY ix_fx_quote_customer (customer_id, created_at),
    CONSTRAINT fk_fx_quote_source_owner FOREIGN KEY (source_account_id, customer_id) REFERENCES bank_account (id, customer_id),
    CONSTRAINT fk_fx_quote_destination_owner FOREIGN KEY (destination_account_id, customer_id) REFERENCES bank_account (id, customer_id),
    CONSTRAINT fk_fx_quote_source_currency FOREIGN KEY (source_account_id, source_currency) REFERENCES bank_account (id, currency),
    CONSTRAINT fk_fx_quote_destination_currency FOREIGN KEY (destination_account_id, destination_currency) REFERENCES bank_account (id, currency),
    CONSTRAINT ck_fx_quote_currencies CHECK (
        (source_currency = 'KRW' AND destination_currency = 'USD') OR
        (source_currency = 'USD' AND destination_currency = 'KRW')
    ),
    CONSTRAINT ck_fx_quote_amounts CHECK (debit_amount > 0 AND credit_amount > 0 AND krw_per_usd > 0),
    CONSTRAINT ck_fx_quote_time CHECK (expires_at > created_at AND (used_at IS NULL OR (used_at >= created_at AND used_at < expires_at)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE bank_transaction
    ADD COLUMN destination_currency CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'KRW',
    ADD COLUMN destination_amount BIGINT NULL,
    ADD COLUMN exchange_quote_ref CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD UNIQUE KEY uq_transaction_destination_currency (id, destination_currency),
    ADD UNIQUE KEY uq_transaction_fx_quote (exchange_quote_ref),
    DROP FOREIGN KEY fk_bank_transaction_destination,
    ADD CONSTRAINT fk_transaction_destination_currency FOREIGN KEY (destination_account_id, destination_currency) REFERENCES bank_account (id, currency),
    ADD CONSTRAINT fk_transaction_fx_quote FOREIGN KEY (exchange_quote_ref) REFERENCES fx_quote (quote_ref),
    DROP CHECK ck_bank_transaction_currency,
    ADD CONSTRAINT ck_bank_transaction_currency CHECK (
        currency = 'KRW' OR (currency = 'USD' AND client_service = 'WONBANK' AND transaction_type IN ('TRANSFER', 'FX_EXCHANGE'))
    ),
    DROP CHECK ck_bank_transaction_type,
    ADD CONSTRAINT ck_bank_transaction_type CHECK (
        transaction_type IN ('TRANSFER','SALARY','PREMIUM','CLAIM_PAYOUT','REWARD','REFUND','ONE_WON_VERIFICATION','MOCK_FUNDING','FX_EXCHANGE')
    ),
    ADD CONSTRAINT ck_transaction_fx_legs CHECK (
        (transaction_type = 'FX_EXCHANGE' AND client_service = 'WONBANK' AND exchange_quote_ref IS NOT NULL
            AND destination_amount IS NOT NULL AND destination_amount > 0 AND destination_currency IN ('KRW','USD') AND destination_currency <> currency)
        OR (transaction_type <> 'FX_EXCHANGE' AND destination_currency = currency
            AND destination_amount IS NULL AND exchange_quote_ref IS NULL)
    );

-- Both sides of a currency exchange keep their own denomination.
-- Generated references preserve the database's currency checks for debit and credit legs.
ALTER TABLE bank_entry
    DROP FOREIGN KEY fk_bank_entry_transaction,
    ADD COLUMN debit_transaction_id BIGINT GENERATED ALWAYS AS (CASE WHEN entry_no <> 2 THEN transaction_id ELSE NULL END) STORED,
    ADD COLUMN credit_transaction_id BIGINT GENERATED ALWAYS AS (CASE WHEN entry_no = 2 THEN transaction_id ELSE NULL END) STORED,
    ADD CONSTRAINT fk_entry_transaction FOREIGN KEY (transaction_id) REFERENCES bank_transaction (id),
    ADD CONSTRAINT fk_entry_debit_currency FOREIGN KEY (debit_transaction_id, currency) REFERENCES bank_transaction (id, currency),
    ADD CONSTRAINT fk_entry_credit_currency FOREIGN KEY (credit_transaction_id, currency) REFERENCES bank_transaction (id, destination_currency);
