-- 보험료 수납과 보험금 지급에 공통으로 사용하는 보험사 계좌 유형.
-- 기존 계좌의 유형이나 잔액은 변경하지 않는다.
ALTER TABLE bank_account
    DROP CHECK ck_bank_account_type,
    ADD CONSTRAINT ck_bank_account_type CHECK (
        account_type IN (
             'CUSTOMER',
             'INSURER_COLLECTION',
             'INSURER_PAYOUT',
             'REWARD_POOL',
             'SYSTEM',
             'INSURER_VERIFICATION',
             'INSURER_OPERATING'
        )
    );