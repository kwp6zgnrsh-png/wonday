ALTER TABLE account_access_grant
    DROP CHECK ck_account_grant_scope,
    ADD CONSTRAINT ck_account_grant_scope CHECK (
        scope IN (
              'ACCOUNT_VERIFY',
              'BALANCE_READ',
              'TRANSACTION_READ',
              'PREMIUM_PAYMENT',
              'PAYOUT_RECEIVE',
              'TRANSFER',
              'SALARY_PAYMENT',
              'SALARY_RECEIVE'
        )
    );