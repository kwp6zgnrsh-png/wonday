-- 로컬 화면/실제 API 통합 검증 전용. 운영 DB나 보험 가입 정책을 구성하는 SQL이 아니다.
-- DB 이름을 고정한다. 기존 insurance_db의 데이터와 분리해서 실행한다.
USE insurance_admin_preview_verify;
SET NAMES utf8mb4;
SET time_zone = '+00:00';
SET @work_day = DATE(UTC_TIMESTAMP() + INTERVAL 9 HOUR);
SET @seed_at = UTC_TIMESTAMP(6);

CREATE TEMPORARY TABLE local_preview_people (n INT PRIMARY KEY, name VARCHAR(100));
INSERT INTO local_preview_people VALUES
 (1,'김지우 · 로컬'),(2,'이서연 · 로컬'),(3,'박도윤 · 로컬'),(4,'최하린 · 로컬'),(5,'정민준 · 로컬'),
 (6,'한서윤 · 로컬'),(7,'오지호 · 로컬'),(8,'신수아 · 로컬'),(9,'윤예준 · 로컬'),(10,'조다은 · 로컬');

START TRANSACTION;
INSERT INTO member (login_id,password_hash,name,role,phone,nationality_type)
SELECT CONCAT('local_preview_worker_',p.n),'!LOCAL_PREVIEW_LOGIN_DISABLED!',p.name,'WORKER',CONCAT('010-0000-',1000+p.n),IF(MOD(p.n,2)=0,'FOREIGN','DOMESTIC')
FROM local_preview_people p WHERE NOT EXISTS (SELECT 1 FROM member m WHERE m.login_id=CONCAT('local_preview_worker_',p.n));
INSERT INTO member (login_id,password_hash,name,role)
SELECT 'local_preview_seed_admin','!LOCAL_PREVIEW_LOGIN_DISABLED!','로컬 데이터 담당자','ADMIN'
WHERE NOT EXISTS (SELECT 1 FROM member WHERE login_id='local_preview_seed_admin');
SET @operator = (SELECT id FROM member WHERE login_id='local_preview_seed_admin');

INSERT INTO insurance_product (product_code,name,description,status)
SELECT 'LOCAL_PREVIEW_WEATHER','우리 WON데이 보험 · 로컬 확인','관리자 API 통합 검증용 합성 상품','ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM insurance_product WHERE product_code='LOCAL_PREVIEW_WEATHER');
SET @product = (SELECT id FROM insurance_product WHERE product_code='LOCAL_PREVIEW_WEATHER');
INSERT INTO product_version (product_id,version_no,sales_start_at,sales_end_at,terms_text,premium_terms,
 eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
SELECT @product,1,'2026-01-01',NULL,'로컬 검증용 약관입니다. 실제 가입/지급 기준이 아닙니다.',JSON_OBJECT('amount',1000),
 JSON_ARRAY('OPEN_FIELD_HARVEST','OPEN_FIELD_TRANSPLANTING','OPEN_FIELD_PESTICIDE_SPRAYING','FACILITY_HARVEST','FACILITY_TRANSPLANTING','FACILITY_PESTICIDE_SPRAYING'),
 JSON_OBJECT('type','NEAREST'),JSON_OBJECT('timezone','GMT+9'),JSON_OBJECT('localVerification',TRUE),JSON_OBJECT('localVerification',TRUE)
WHERE NOT EXISTS (SELECT 1 FROM product_version WHERE product_id=@product AND version_no=1);
SET @version = (SELECT id FROM product_version WHERE product_id=@product AND version_no=1);

INSERT INTO platform_link (member_id,platform_worker_id,consent_version,consented_at)
SELECT m.id,900000+p.n,'farm-platform-v1',@seed_at-INTERVAL 30 DAY FROM local_preview_people p
JOIN member m ON m.login_id=CONCAT('local_preview_worker_',p.n)
WHERE p.n<=9 AND NOT EXISTS (SELECT 1 FROM platform_link l WHERE l.member_id=m.id AND l.revoked_at IS NULL);
-- 9번은 계약만, 10번은 회원가입만 한 고객으로 남긴다.
INSERT INTO insurance_contract (member_id,product_version_id,accepted_at,coverage_from,coverage_to,status)
SELECT m.id,@version,@seed_at-INTERVAL 30 DAY,@seed_at-INTERVAL 30 DAY,@seed_at+INTERVAL 60 DAY,'ACTIVE'
FROM local_preview_people p JOIN member m ON m.login_id=CONCAT('local_preview_worker_',p.n)
WHERE p.n<=9 AND NOT EXISTS (SELECT 1 FROM insurance_contract c WHERE c.member_id=m.id AND c.product_version_id=@version);

CREATE TEMPORARY TABLE local_preview_work (n INT PRIMARY KEY, snapshot JSON NOT NULL);
INSERT INTO local_preview_work
SELECT p.n,JSON_OBJECT('assignmentId',990000+p.n,'workerId',900000+p.n,
 'confirmedAt',CONCAT(DATE_FORMAT(@work_day-INTERVAL 5 DAY,'%Y-%m-%d'),'T09:00:00+09:00'),
 'agreedWorkDate',DATE_FORMAT(@work_day,'%Y-%m-%d'),'agreedTimeZone','GMT+9',
 'agreedWorkLocation',CONCAT('경기도 가평군 로컬 검증 농장 ',p.n),'agreedCropCode','CABBAGE','agreedWorkTypeCode','HARVEST',
 'agreedWorkGroupId',ELT(MOD(p.n-1,6)+1,'OPEN_FIELD_HARVEST','OPEN_FIELD_TRANSPLANTING','OPEN_FIELD_PESTICIDE_SPRAYING','FACILITY_HARVEST','FACILITY_TRANSPLANTING','FACILITY_PESTICIDE_SPRAYING'),
 'agreedStartAt',CONCAT(DATE_FORMAT(@work_day,'%Y-%m-%d'),'T08:00:00+09:00'),
 'agreedEndAt',CONCAT(DATE_FORMAT(@work_day,'%Y-%m-%d'),'T17:00:00+09:00'),
 'agreedBreakStartAt',NULL,'agreedBreakEndAt',NULL,'agreedDailyWage',110000+p.n*1000,
 'agreedLatitude',37.83+p.n*0.0001,'agreedLongitude',127.51+p.n*0.0001)
FROM local_preview_people p WHERE p.n<=8;

INSERT INTO platform_work_event (platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,
 occurred_at,reason_code,reason_detail,source_updated_at,received_at,work_snapshot,source_payload,
 intake_processed_at,intake_result,intake_next_attempt_at)
SELECT l.id,980000+p.n,'local-preview-1',990000+p.n,'CANCELLED',
 TIMESTAMP(@work_day-INTERVAL 1 DAY,'07:00:00'),'WEATHER',CONCAT(ELT(MOD(p.n-1,3)+1,'강수','강풍','온열'),'로 취소된 로컬 합성 근무'),
 TIMESTAMP(@work_day-INTERVAL 1 DAY,'07:00:00'),@seed_at,w.snapshot,
 JSON_OBJECT('weatherReasonCode',ELT(MOD(p.n-1,3)+1,'RAIN','WIND','HEAT')),
 @seed_at,'CREATED',@seed_at
FROM local_preview_people p JOIN member m ON m.login_id=CONCAT('local_preview_worker_',p.n)
JOIN platform_link l ON l.member_id=m.id AND l.revoked_at IS NULL JOIN local_preview_work w ON w.n=p.n
WHERE NOT EXISTS (SELECT 1 FROM platform_work_event e WHERE e.source_change_id=980000+p.n AND e.source_version='local-preview-1');

INSERT INTO claim_case (contract_id,platform_assignment_id,trigger_event_id,opened_via,work_snapshot,status,opened_at,updated_at)
SELECT c.id,990000+p.n,e.id,'AUTO',w.snapshot,IF(p.n<=6,'REVIEWING','REJECTED'),@seed_at,@seed_at
FROM local_preview_people p JOIN member m ON m.login_id=CONCAT('local_preview_worker_',p.n)
JOIN insurance_contract c ON c.member_id=m.id AND c.product_version_id=@version
JOIN platform_work_event e ON e.source_change_id=980000+p.n AND e.source_version='local-preview-1'
JOIN local_preview_work w ON w.n=p.n
WHERE NOT EXISTS (SELECT 1 FROM claim_case cc WHERE cc.contract_id=c.id AND cc.platform_assignment_id=990000+p.n);
INSERT INTO claim_history (claim_case_id,actor_id,action,from_status,to_status,reason,created_at)
SELECT cc.id,NULL,'AUTO_RECEIVED',NULL,'REVIEWING','로컬 SQL 검증용 자동 접수 이력',@seed_at
FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id
WHERE c.product_version_id=@version AND NOT EXISTS (SELECT 1 FROM claim_history h WHERE h.claim_case_id=cc.id AND h.action='AUTO_RECEIVED');
INSERT INTO claim_history (claim_case_id,actor_id,action,from_status,to_status,reason,created_at)
SELECT cc.id,@operator,'REJECT','REVIEWING','REJECTED','로컬 검증: 취소 확인서 보완 필요',@seed_at
FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id
WHERE c.product_version_id=@version AND cc.status='REJECTED'
AND NOT EXISTS (SELECT 1 FROM claim_history h WHERE h.claim_case_id=cc.id AND h.action='REJECT');
INSERT INTO claim_weather_station (claim_case_id,station_id,distance_meters,selection_rule,selected_at)
SELECT cc.id,s.id,1200+cc.id,'NEAREST_RDA_GYEONGGI_V1',@seed_at
FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id
JOIN weather_station s ON s.provider='RDA' AND s.station_code='477802A001'
WHERE c.product_version_id=@version AND NOT EXISTS (SELECT 1 FROM claim_weather_station cs WHERE cs.claim_case_id=cc.id);

-- 원본 수집 요청을 보내지 않는다. 실패 이력 UI 확인을 위한 명시적인 SQL 합성 작업이다.
INSERT INTO weather_collection_job (station_code,observation_date,state,attempt_count,last_error_code,created_at,updated_at)
SELECT '477802A001',@work_day,'FAILED',1,'WEATHER_SERVICE_UNAVAILABLE',@seed_at,@seed_at
WHERE NOT EXISTS (SELECT 1 FROM weather_collection_job WHERE station_code='477802A001' AND observation_date=@work_day);
SET @weather_job=(SELECT id FROM weather_collection_job WHERE station_code='477802A001' AND observation_date=@work_day);
INSERT INTO weather_collection_attempt (job_id,attempt_number,requested_by_member_id,request_key,trigger_type,state,started_at,finished_at,error_code)
SELECT @weather_job,1,@operator,UUID(),'COLLECT','FAILED',@seed_at,@seed_at,'WEATHER_SERVICE_UNAVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM weather_collection_attempt WHERE job_id=@weather_job AND attempt_number=1);
COMMIT;
SELECT 'local_seed_complete' AS result,(SELECT COUNT(*) FROM member WHERE login_id LIKE 'local_preview_worker_%') AS workers,
 (SELECT COUNT(*) FROM insurance_contract WHERE product_version_id=@version) AS contracts,
 (SELECT COUNT(*) FROM claim_case cc JOIN insurance_contract c ON c.id=cc.contract_id WHERE c.product_version_id=@version) AS claims;
