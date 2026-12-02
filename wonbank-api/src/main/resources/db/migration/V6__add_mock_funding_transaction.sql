ALTER TABLE bank_transaction
    DROP CHECK ck_bank_transaction_type,
    DROP CHECK ck_bank_transaction_amount,

    MODIFY COLUMN source_account_id BIGINT NULL,

    ADD CONSTRAINT ck_bank_transaction_type CHECK (
        transaction_type IN (
             'TRANSFER',
             'SALARY',
             'PREMIUM',
             'CLAIM_PAYOUT',
             'REWARD',
             'REFUND',
             'ONE_WON_VERIFICATION',
             'MOCK_FUNDING'
        )
    ),

    ADD CONSTRAINT ck_bank_transaction_amount CHECK (
        amount > 0
            AND (
            (
            transaction_type = 'MOCK_FUNDING'
                AND source_account_id IS NULL
            )
            OR (
            transaction_type <> 'MOCK_FUNDING'
                AND source_account_id IS NOT NULL
                AND source_account_id <> destination_account_id
            )
        )
    ),

    ADD CONSTRAINT ck_bank_transaction_mock_funding CHECK (
        transaction_type <> 'MOCK_FUNDING'
            OR (
            client_service = 'WONBANK'
                AND debit_grant_id IS NULL
                AND reversal_of_transaction_id IS NULL
        )
    );