-- 운영 전달용 공고 목록 시연 데이터 (MySQL 8.0.16+ / 현재 V16 스키마)
-- Flyway 마이그레이션이 아니다. 서버 담당자가 대상 DB를 선택한 전용 새 연결에서 실행한다.
-- 아래 두 설정만 수정한다. 비밀번호/암호화 키/개인정보를 이 파일에 넣지 않는다.
-- 같은 DB + 고용주 + 고정 표식은 동일 묶음이다. 재실행은 기존 공고/일정을 변경하지 않는다.
-- 신규 묶음의 50개 일정은 서울 기준 7~20일 뒤(14일)에 날짜별 3~4개로 분산한다.
SET NAMES utf8mb4;
SET @demo_expected_database = 'farm_db';
SET @demo_employer_login_id = 'REPLACE_WITH_EXISTING_EMPLOYER_LOGIN_ID';

-- CREATE ROUTINE / EXECUTE / ALTER ROUTINE 권한이 필요하다.
-- 같은 이름의 루틴이 남아 있으면 생성 단계에서 중단한다. 임의로 덮어쓰지 않는다.
DELIMITER $$

CREATE PROCEDURE seed_farm_job_list_v1(
    IN p_expected_database VARCHAR(64),
    IN p_employer_login_id VARCHAR(100)
)
SQL SECURITY INVOKER
MODIFIES SQL DATA
BEGIN
    DECLARE v_employer_id BIGINT DEFAULT NULL;
    DECLARE v_role VARCHAR(32) DEFAULT NULL;
    DECLARE v_now_utc DATETIME(6);
    DECLARE v_base_date DATE;
    DECLARE v_first_day DATE;
    DECLARE v_second_day DATE;
    DECLARE v_day_offset INT;
    DECLARE v_index INT DEFAULT 1;
    DECLARE v_posting_id BIGINT DEFAULT NULL;
    DECLARE v_matches INT DEFAULT 0;
    DECLARE v_existing INT DEFAULT 0;
    DECLARE v_marked INT DEFAULT 0;
    DECLARE v_schedule_count INT DEFAULT 0;
    DECLARE v_inserted INT DEFAULT 0;
    DECLARE v_checked INT DEFAULT 0;
    DECLARE v_started BOOLEAN DEFAULT FALSE;
    DECLARE v_prefix VARCHAR(100) DEFAULT '[운영 시연 farm-job-list-v1] ';
    DECLARE v_title VARCHAR(200);
    DECLARE v_error VARCHAR(128);

    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        IF v_started THEN
            ROLLBACK;
        END IF;
        RESIGNAL;
    END;

    IF DATABASE() IS NULL OR p_expected_database IS NULL
        OR BINARY DATABASE() <> BINARY p_expected_database THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '선택 DB와 expected_database가 다릅니다.';
    END IF;
    IF p_employer_login_id IS NULL OR TRIM(p_employer_login_id) = ''
        OR p_employer_login_id = 'REPLACE_WITH_EXISTING_EMPLOYER_LOGIN_ID' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '기존 시연 고용주의 login_id를 지정하세요.';
    END IF;
    IF @@SESSION.autocommit <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'autocommit=1인 전용 새 연결에서 실행하세요.';
    END IF;

    -- 신규 테이블/컬럼은 만들지 않는다. V16 적용 여부와 트랜잭션 엔진을 확인한다.
    SELECT COUNT(*) INTO v_checked
      FROM flyway_schema_history WHERE version = '16' AND success = 1;
    IF v_checked <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '농업 DB에 V16이 정상 적용되어야 합니다.';
    END IF;
    SELECT COUNT(*) INTO v_checked
      FROM information_schema.tables
     WHERE table_schema = DATABASE()
       AND table_name IN ('member', 'job_posting', 'work_schedule')
       AND engine = 'InnoDB';
    IF v_checked <> 3 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '회원/공고/일정 테이블은 InnoDB여야 합니다.';
    END IF;

    START TRANSACTION;
    SET v_started = TRUE;

    -- 회원은 변경하지 않는다. 같은 고용주의 시연 준비를 이 행 잠금으로 직렬화한다.
    SELECT id, role INTO v_employer_id, v_role
      FROM member WHERE login_id = p_employer_login_id FOR UPDATE;
    IF v_employer_id IS NULL OR v_role IS NULL OR BINARY v_role <> BINARY 'EMPLOYER' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '지정한 login_id의 EMPLOYER 계정이 없습니다.';
    END IF;

    -- 서버/세션 시간대에 의존하지 않고, 잠금 후 서울 기준 날짜를 한 번만 확정한다.
    SET v_now_utc = UTC_TIMESTAMP(6);
    SET v_base_date = DATE(DATE_ADD(v_now_utc, INTERVAL 9 HOUR));

    -- 제목 표식과 01~25 번호는 이 스크립트의 재실행 식별자다.
    -- 일부만 남았거나 같은 제목이 중복된 경우, 새로 보충하거나 덮어쓰지 않고 중단한다.
    WHILE v_index <= 25 DO
        SET v_title = CONCAT(v_prefix, '노지당근 수확 ', LPAD(v_index, 2, '0'));
        SELECT COUNT(*), MIN(id) INTO v_matches, v_posting_id
          FROM job_posting
         WHERE employer_id = v_employer_id AND BINARY title = BINARY v_title;
        IF v_matches > 1 THEN
            SET v_error = CONCAT('동일 시연 제목 중복: ', LPAD(v_index, 2, '0'));
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = v_error;
        END IF;
        IF v_matches = 1 THEN
            SET v_existing = v_existing + 1;
            SELECT COUNT(*) INTO v_schedule_count
              FROM work_schedule WHERE job_posting_id = v_posting_id;
            IF v_schedule_count <> 2 THEN
                SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '기존 시연 공고의 일정 수가 2개가 아닙니다.';
            END IF;
        END IF;
        SET v_index = v_index + 1;
    END WHILE;

    SELECT COUNT(*) INTO v_marked
      FROM job_posting
     WHERE employer_id = v_employer_id
       AND BINARY LEFT(title, CHAR_LENGTH(v_prefix)) = BINARY v_prefix;
    IF v_marked <> v_existing OR v_existing NOT IN (0, 25) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '시연 표식의 일부 누락/제목 변경이 있습니다. 기존 자료를 확인하세요.';
    END IF;

    IF v_existing = 0 THEN
        SET v_index = 1;
        WHILE v_index <= 25 DO
            SET v_title = CONCAT(v_prefix, '노지당근 수확 ', LPAD(v_index, 2, '0'));
            INSERT INTO job_posting (
                employer_id, title, description, crop_code, work_type_code,
                work_group_id, work_location, latitude, longitude, time_zone,
                default_headcount, default_daily_wage
            ) VALUES (
                v_employer_id, v_title,
                '실제 채용이 아닌 공고 목록·상세·페이지 이동 확인용 시연 자료입니다. 시연 좌표이며 실제 작업지를 뜻하지 않습니다.',
                'VC03110300110300', '0058', 'OPEN_FIELD_HARVEST',
                '경기도 이천시 시연 농장 (가상 작업지)', 37.280000, 127.440000, 'GMT+9',
                3, 120000 + (v_index - 1) * 1000
            );
            SET v_posting_id = LAST_INSERT_ID();

            -- 01: +7/+8일, 02: +9/+10일, ... 07: +19/+20일 후 다시 순환한다.
            -- 공고당 서로 다른 2일, 전체 14일에 각 3~4개 일정으로 배치한다.
            SET v_day_offset = 7 + MOD((v_index - 1) * 2, 14);
            SET v_first_day = DATE_ADD(v_base_date, INTERVAL v_day_offset DAY);
            SET v_second_day = DATE_ADD(v_first_day, INTERVAL 1 DAY);

            -- planned_* / break_*는 UTC가 아닌 공고 시간대(GMT+9)의 현지 일시다.
            -- updated_at은 UTC로 명시한다. 최초 등록처럼 조건 버전 1 / OPEN만 생성한다.
            INSERT INTO work_schedule (
                job_posting_id, work_date, planned_start_at, planned_end_at,
                break_start_at, break_end_at, status, terms_version, updated_at
            ) VALUES
            (
                v_posting_id, v_first_day,
                TIMESTAMP(v_first_day, '09:00:00'), TIMESTAMP(v_first_day, '17:00:00'),
                TIMESTAMP(v_first_day, '12:00:00'), TIMESTAMP(v_first_day, '13:00:00'),
                'OPEN', 1, v_now_utc
            ),
            (
                v_posting_id, v_second_day,
                TIMESTAMP(v_second_day, '10:00:00'), TIMESTAMP(v_second_day, '15:00:00'),
                NULL, NULL, 'OPEN', 1, v_now_utc
            );

            SET v_inserted = v_inserted + 1;
            SET v_index = v_index + 1;
        END WHILE;
    END IF;

    COMMIT;
    SET v_started = FALSE;

    -- 최초 생성: 25 / 50, 동일 재실행: 0 / 0. 아래 결과를 담당자 간에 공유한다.
    SELECT DATABASE() AS target_database, v_employer_id AS employer_id,
           p_employer_login_id AS employer_login_id,
           v_inserted AS inserted_postings, v_inserted * 2 AS inserted_schedules,
           v_existing AS reused_postings,
           IF(v_inserted > 0, v_base_date, NULL) AS new_batch_base_date_seoul;

    -- 재실행 시에도 현재 저장값을 보여준다. 지난 일정을 미래로 옮기거나 상태를 되돌리지 않는다.
    SELECT p.id AS job_posting_id, p.title, p.work_group_id, p.default_headcount,
           p.default_daily_wage, s.id AS work_schedule_id, s.work_date, s.status,
           s.terms_version, s.planned_start_at, s.planned_end_at,
           s.break_start_at, s.break_end_at,
           (s.status = 'OPEN' AND s.planned_start_at >
                DATE_ADD(UTC_TIMESTAMP(6), INTERVAL 9 HOUR)) AS before_start_open
      FROM job_posting p JOIN work_schedule s ON s.job_posting_id = p.id
     WHERE p.employer_id = v_employer_id
       AND BINARY LEFT(p.title, CHAR_LENGTH(v_prefix)) = BINARY v_prefix
     ORDER BY p.id DESC, s.work_date, s.id;
END$$

DELIMITER ;

CALL seed_farm_job_list_v1(@demo_expected_database, @demo_employer_login_id);
DROP PROCEDURE seed_farm_job_list_v1;