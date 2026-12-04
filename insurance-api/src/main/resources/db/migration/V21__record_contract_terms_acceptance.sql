-- 기존 계약은 팀의 데이터 보정 방침에 따라 약관 동의 완료로 기록한다.
-- 향후 컬럼을 생략한 INSERT에서는 동의를 추정하지 않도록 기본값은 FALSE로 둔다.
ALTER TABLE insurance_contract
    ADD COLUMN terms_accepted BOOLEAN NOT NULL DEFAULT FALSE AFTER product_version_id;

UPDATE insurance_contract SET terms_accepted = TRUE;
