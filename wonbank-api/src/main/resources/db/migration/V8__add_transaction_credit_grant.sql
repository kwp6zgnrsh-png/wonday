ALTER TABLE bank_transaction
    ADD COLUMN credit_grant_id BIGINT NULL AFTER debit_grant_id,

    ADD KEY ix_bank_transaction_credit_grant (
        credit_grant_id,
        destination_account_id,
        client_service
    ),

    ADD CONSTRAINT fk_bank_transaction_credit_grant
        FOREIGN KEY (
            credit_grant_id,
            destination_account_id,
            client_service
        )
        REFERENCES account_access_grant (
            id,
            account_id,
            service_code

        );