-- null은 최초 납부 전이다. 이전 버전에서 시작한 납부는 현금 전액으로 고정한다.
ALTER TABLE premium_bill
    ADD COLUMN honey_amount BIGINT NULL AFTER amount,
    ADD CONSTRAINT ck_premium_bill_honey_amount
        CHECK (honey_amount IS NULL OR (honey_amount >= 0 AND honey_amount <= amount));

UPDATE premium_bill
SET honey_amount = 0
WHERE requested_at IS NOT NULL OR status = 'PAID' OR payment_attempt_number > 1;
