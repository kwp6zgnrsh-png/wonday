-- 시연 DB 전용. 먼저 honey-premium-payments.md의 정산 계좌 생성·모의 충전을 완료한다.
-- {{...}} 값을 치환한 뒤 전체를 같은 MySQL 연결에서 실행한다. 오류 시 ROLLBACK한다.
-- 같은 고객·업무 참조의 재실행은 추가 적립하지 않는다. 업무 참조는 동일 시연 적립 건에 고정한다.
SET @demo_customer_ref = '{{CUSTOMER_REF}}';
SET @demo_pool_ref = '{{POOL_REF}}';
SET @demo_business_ref = '{{BUSINESS_REF}}';
SET @demo_points = {{POINTS}};
SET @demo_customer_id = NULL;
SET @demo_pool_balance = NULL;

START TRANSACTION;
SELECT id INTO @demo_customer_id
FROM bank_customer
WHERE customer_ref = @demo_customer_ref AND customer_type = 'INDIVIDUAL' AND status = 'ACTIVE'
FOR UPDATE;

INSERT INTO honey_wallet(customer_id, balance, version)
VALUES (@demo_customer_id, 0, 0)
ON DUPLICATE KEY UPDATE customer_id = customer_id;

SELECT balance INTO @demo_balance_before
FROM honey_wallet WHERE customer_id = @demo_customer_id FOR UPDATE;

SELECT account.balance INTO @demo_pool_balance
FROM bank_account account JOIN bank_customer owner ON owner.id = account.customer_id
WHERE account.account_ref = @demo_pool_ref AND account.account_type = 'REWARD_POOL'
  AND account.status = 'ACTIVE' AND account.bank_code = '020' AND account.currency = 'KRW'
  AND owner.customer_type = 'CORPORATE' AND owner.status = 'ACTIVE'
FOR UPDATE;

-- 전체 미사용 포인트 이상으로 원화 재원이 준비되어 있는 경우에만 시연 포인트를 적립한다.
INSERT INTO honey_entry(entry_ref, customer_id, entry_type, business_ref, amount_signed, balance_after, created_at)
SELECT UUID(), @demo_customer_id, 'REWARD', @demo_business_ref, @demo_points,
       @demo_balance_before + @demo_points, UTC_TIMESTAMP(6)
WHERE @demo_points > 0
  AND @demo_pool_balance >= (SELECT COALESCE(SUM(balance), 0) FROM honey_wallet) + @demo_points
  AND NOT EXISTS (
      SELECT 1 FROM honey_entry WHERE customer_id = @demo_customer_id
        AND entry_type = 'REWARD' AND business_ref = @demo_business_ref
  );
SET @demo_awarded = ROW_COUNT();
UPDATE honey_wallet SET balance = balance + @demo_points, version = version + 1
WHERE customer_id = @demo_customer_id AND @demo_awarded = 1;
COMMIT;

SELECT @demo_awarded AS newly_awarded, balance FROM honey_wallet WHERE customer_id = @demo_customer_id;
SELECT entry_type, business_ref, amount_signed, balance_after FROM honey_entry
WHERE customer_id = @demo_customer_id AND business_ref = @demo_business_ref;
