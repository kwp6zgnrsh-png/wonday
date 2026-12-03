-- 기존 더미 상품 자동 정리 SQL / MySQL 8 / V20 이상. 운영 DB에서는 실행하지 않았습니다.
-- 회원·도농 연동·기상·원본 취소 기록은 삭제하지 않습니다.
-- 상품 코드 WONDAY-FARM-WEATHER-ANNUAL로 기존 상품을 자동 선택합니다. ID 입력은 필요하지 않습니다.
-- 해당 코드는 UNIQUE이며, 정식 PROJECT_CONFIRMED 상품은 아래 검증에서 삭제를 차단합니다.
-- 상품 코드가 없거나 더미 표시/메타데이터가 맞지 않아도 다른 상품을 대신 삭제하지 않습니다.
-- 승인/지급 기록 또는 진행 중 AI 작업이 있으면 중단합니다. 삭제는 복구용 트랜잭션이 아닙니다.
-- 금액/승인 행이 없어도 접수 상태가 APPROVED·PAID이면 삭제하지 않습니다.
-- 먼저 더미 정리를 완료한 뒤 register-annual-project-product.sql을 실행합니다.
SET NAMES utf8mb4;
USE insurance_db;
SET @wonday_dummy_product_id = (
 SELECT id FROM insurance_product WHERE product_code='WONDAY-FARM-WEATHER-ANNUAL'
);
-- 아래 출력은 실행 결과 확인용이며, 운영자가 조회 후 ID를 수정하는 단계는 없습니다.
SELECT p.id,p.product_code,p.name,
 (SELECT COUNT(*) FROM product_version v WHERE v.product_id=p.id) versions,
 (SELECT COUNT(*) FROM insurance_contract c JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=p.id) contracts,
 (SELECT COUNT(*) FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=p.id) claims
FROM insurance_product p WHERE p.id=@wonday_dummy_product_id;

DELIMITER $$
DROP PROCEDURE IF EXISTS wonday_cleanup_dummy_product_20261203$$
CREATE PROCEDURE wonday_cleanup_dummy_product_20261203(IN selected_product BIGINT)
BEGIN
 DECLARE selected_name VARCHAR(150) DEFAULT NULL;
 DECLARE selected_code VARCHAR(64) DEFAULT NULL;
 DECLARE EXIT HANDLER FOR SQLEXCEPTION BEGIN ROLLBACK; RESIGNAL; END;
 IF selected_product IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Expected legacy product code was not found; nothing was deleted'; END IF;
 START TRANSACTION;
 SELECT name,product_code INTO selected_name,selected_code FROM insurance_product WHERE id=selected_product FOR UPDATE;
 IF selected_name IS NULL THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Product not found'; END IF;
 SELECT id FROM product_version WHERE product_id=selected_product ORDER BY id FOR UPDATE;
 SELECT c.id FROM insurance_contract c JOIN product_version v ON v.id=c.product_version_id
   WHERE v.product_id=selected_product ORDER BY c.id FOR UPDATE;
 IF EXISTS(SELECT 1 FROM product_version WHERE product_id=selected_product AND
     (JSON_UNQUOTE(JSON_EXTRACT(premium_terms,'$.priceBasis'))='PROJECT_CONFIRMED' OR JSON_UNQUOTE(JSON_EXTRACT(premium_terms,'$.status'))='PROJECT_CONFIRMED')) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Confirmed project product is protected';
 END IF;
 IF selected_name NOT LIKE '[더미]%' AND NOT(selected_code='WONDAY-FARM-WEATHER-ANNUAL' AND EXISTS(
     SELECT 1 FROM product_version WHERE product_id=selected_product AND
     (JSON_UNQUOTE(JSON_EXTRACT(premium_terms,'$.priceBasis'))='PROJECT_DEMO' OR JSON_UNQUOTE(JSON_EXTRACT(premium_terms,'$.status')) IN ('DEMO_FIXED','PENDING_PRICING')))) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Product is not explicitly marked as a dummy';
 END IF;
 IF EXISTS(SELECT 1 FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id
    JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product AND cc.status IN ('APPROVED','PAID'))
 OR EXISTS(SELECT 1 FROM insurance_payout p JOIN claim_case cc ON cc.id=p.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
    JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product)
 OR EXISTS(SELECT 1 FROM claim_approval a JOIN claim_case cc ON cc.id=a.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
    JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Approval or payout records exist; manual review required';
 END IF;
 IF EXISTS(SELECT 1 FROM ai_analysis_job j JOIN risk_assessment r ON r.id=j.assessment_id JOIN claim_case cc ON cc.id=r.claim_case_id
    JOIN insurance_contract c ON c.id=cc.contract_id JOIN product_version v ON v.id=c.product_version_id
    WHERE v.product_id=selected_product AND j.status NOT IN ('SUCCEEDED','FAILED','COMPLETED','CANCELLED')) THEN
   SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='AI work is not terminal; do not delete in-flight jobs';
 END IF;
 DELETE o FROM outbox_event o JOIN ai_analysis_job j ON j.id=o.job_id JOIN risk_assessment r ON r.id=j.assessment_id
   JOIN claim_case cc ON cc.id=r.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE j FROM ai_analysis_job j JOIN risk_assessment r ON r.id=j.assessment_id JOIN claim_case cc ON cc.id=r.claim_case_id
   JOIN insurance_contract c ON c.id=cc.contract_id JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE h FROM claim_history h JOIN claim_case cc ON cc.id=h.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
   JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE d FROM claim_document d JOIN claim_case cc ON cc.id=d.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
   JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE s FROM claim_weather_station s JOIN claim_case cc ON cc.id=s.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
   JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE r FROM risk_assessment r JOIN claim_case cc ON cc.id=r.claim_case_id JOIN insurance_contract c ON c.id=cc.contract_id
   JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE cc FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE c FROM insurance_contract c JOIN product_version v ON v.id=c.product_version_id WHERE v.product_id=selected_product;
 DELETE b FROM claim_payout_band b JOIN product_version v ON v.id=b.product_version_id WHERE v.product_id=selected_product;
 DELETE FROM product_version WHERE product_id=selected_product;
 DELETE FROM insurance_product WHERE id=selected_product;
 COMMIT;
END$$
DELIMITER ;
CALL wonday_cleanup_dummy_product_20261203(@wonday_dummy_product_id);
DROP PROCEDURE wonday_cleanup_dummy_product_20261203;
