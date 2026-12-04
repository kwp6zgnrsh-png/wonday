-- 기존 계약은 팀의 데이터 보정 방침에 따라 약관 동의 완료로 기록한다.
-- 향후 컬럼을 생략한 INSERT에서는 동의를 추정하지 않도록 기본값은 FALSE로 둔다.
-- MySQL은 DDL을 즉시 커밋한다. 보정 실패 후 repair/migrate 시 이미 추가된 컬럼을 보존한다.
SET @contract_terms_column_ddl = (
    SELECT IF(COUNT(*) = 0,
        'ALTER TABLE insurance_contract ADD COLUMN terms_accepted BOOLEAN NOT NULL DEFAULT FALSE AFTER product_version_id',
        'SELECT 1')
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'insurance_contract'
      AND column_name = 'terms_accepted'
);
PREPARE contract_terms_column_statement FROM @contract_terms_column_ddl;
EXECUTE contract_terms_column_statement;
DEALLOCATE PREPARE contract_terms_column_statement;

UPDATE insurance_contract SET terms_accepted = TRUE;
