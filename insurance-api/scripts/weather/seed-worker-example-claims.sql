-- LOCAL insurance_db only. Requires V22 and seed-worker-example-weather.sql.
-- Six synthetic cancelled assignments / claims matching worker/examples CSVs.
-- No existing claim, member, product, weather source, or result is overwritten.
-- This is not a Flyway migration. Run using mysql SOURCE without --force.
-- R1 uses RAIN, R2 uses HEAT; all work is OPEN_FIELD_HARVEST, 08:00-17:00 KST.
-- JSON timestamps preserve +09:00; DATETIME columns follow existing UTC storage.
-- A disabled-login fixture worker owns one dedicated historical test contract.
-- Assignment/change IDs 900000000001..900000000006 and worker ID 900000000000
-- are synthetic external IDs, not records inserted into the farm database.
-- Expected percentages describe the worker's plan2 reference policy only.
-- No payout bands, assessments, analysis jobs, approvals or payments are seeded.
-- Re-running preserves current claim status and existing calculation results.
USE insurance_db;
SET NAMES utf8mb4;

DROP TEMPORARY TABLE IF EXISTS _worker_claim_examples;
DROP TEMPORARY TABLE IF EXISTS _worker_claim_source_ids;

CREATE TEMPORARY TABLE _worker_claim_examples (
    example_file VARCHAR(100) PRIMARY KEY,
    target_index VARCHAR(2) NOT NULL,
    expected_percent INT NOT NULL,
    work_date DATE NOT NULL,
    station_code VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    assignment_id BIGINT NOT NULL UNIQUE,
    expected_rows INT NOT NULL,
    work_snapshot JSON NULL,
    source_payload JSON NULL
);

INSERT INTO _worker_claim_examples (
    example_file, target_index, expected_percent, work_date,
    station_code, assignment_id, expected_rows
) VALUES
    ('R1_20pct_2026-07-08_456871A001.csv', 'R1', 20, '2026-07-08', '456871A001', 900000000001, 199),
    ('R1_40pct_2026-07-21_486831E011.csv', 'R1', 40, '2026-07-21', '486831E011', 900000000002, 199),
    ('R1_70pct_2026-07-09_456871A001.csv', 'R1', 70, '2026-07-09', '456871A001', 900000000003, 199),
    ('R2_20pct_2026-08-03_413813A001.csv', 'R2', 20, '2026-08-03', '413813A001', 900000000004, 54),
    ('R2_40pct_2026-08-04_412040A002.csv', 'R2', 40, '2026-08-04', '412040A002', 900000000005, 54),
    ('R2_70pct_2026-08-07_486803A001.csv', 'R2', 70, '2026-08-07', '486803A001', 900000000006, 54);

CREATE TEMPORARY TABLE _worker_claim_source_ids (
    station_code VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_date DATE NOT NULL,
    collection_id BIGINT NOT NULL,
    PRIMARY KEY (station_code, source_date)
);

DROP PROCEDURE IF EXISTS _local_seed_worker_example_claims;
DELIMITER $$
CREATE PROCEDURE _local_seed_worker_example_claims()
BEGIN
    DECLARE seed_at DATETIME(6);
    DECLARE fixture_member_id BIGINT;
    DECLARE fixture_link_id BIGINT;
    DECLARE fixture_worker_id BIGINT;
    DECLARE fixture_product_id BIGINT;
    DECLARE fixture_version_id BIGINT;
    DECLARE fixture_contract_id BIGINT;

    DECLARE EXIT HANDLER FOR SQLEXCEPTION
    BEGIN
        ROLLBACK;
        RESIGNAL;
    END;

    IF DATABASE() <> 'insurance_db' THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Use local insurance_db only';
    END IF;

    START TRANSACTION;
    SET seed_at = UTC_TIMESTAMP(6);

    IF (SELECT COUNT(*) FROM _worker_claim_examples) <> 6 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Expected six example cases';
    END IF;

    IF (SELECT COUNT(*) FROM _worker_claim_examples x
        JOIN weather_station w ON w.provider = 'RDA'
         AND w.station_code = x.station_code AND w.enabled = TRUE) <> 6 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Required enabled RDA station metadata missing';
    END IF;

    -- Same selection rule as WeatherAssessmentObservationReader: latest success
    -- for each station/source day. Do not create claims against absent weather.
    INSERT INTO _worker_claim_source_ids
    SELECT c.station_code, c.observation_date, MAX(c.id)
    FROM _worker_claim_examples x
    JOIN weather_collection c ON c.station_code = x.station_code
     AND c.observation_date BETWEEN
         CASE WHEN x.target_index = 'R1' THEN DATE_SUB(x.work_date, INTERVAL 1 DAY)
              ELSE x.work_date END AND x.work_date
    JOIN weather_collection_normalization n ON n.collection_id = c.id
     AND n.normalization_version = 'rda-tenmin-v1' AND n.state = 'SUCCEEDED'
    GROUP BY c.station_code, c.observation_date;

    IF (SELECT COUNT(*) FROM _worker_claim_source_ids) <> 8 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Run seed-worker-example-weather.sql first';
    END IF;

    IF EXISTS (
        SELECT 1 FROM _worker_claim_examples x
        WHERE (
            SELECT COUNT(DISTINCT o.observed_at)
            FROM _worker_claim_source_ids s
            JOIN weather_station w ON w.provider = 'RDA' AND w.station_code = s.station_code
            JOIN weather_observation o ON o.station_id = w.id
             AND o.source_collection_id = s.collection_id
             AND o.normalization_version = 'rda-tenmin-v1'
             AND o.source_observation_date = s.source_date
            WHERE s.station_code = x.station_code
              AND s.source_date BETWEEN
                  CASE WHEN x.target_index = 'R1' THEN DATE_SUB(x.work_date, INTERVAL 1 DAY)
                       ELSE x.work_date END AND x.work_date
              AND o.observed_at BETWEEN
                  DATE_SUB(
                      CASE WHEN x.target_index = 'R1'
                           THEN TIMESTAMP(DATE_SUB(x.work_date, INTERVAL 1 DAY), '08:00:00')
                           ELSE TIMESTAMP(x.work_date, '08:10:00') END,
                      INTERVAL 9 HOUR
                  )
                  AND DATE_SUB(TIMESTAMP(x.work_date, '17:00:00'), INTERVAL 9 HOUR)
              AND CASE WHEN x.target_index = 'R1'
                       THEN o.wind_speed_ms IS NOT NULL AND o.rainfall_mm IS NOT NULL
                       ELSE o.temperature_c IS NOT NULL AND o.humidity_pct IS NOT NULL END
        ) <> x.expected_rows
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Latest normalized weather does not cover all example intervals';
    END IF;

    INSERT INTO member (login_id, password_hash, name, role, nationality_type)
    SELECT 'local-worker-example-owner', '!LOCAL_WORKER_EXAMPLE_LOGIN_DISABLED!',
           'Local Example Worker', 'WORKER', 'DOMESTIC'
    WHERE NOT EXISTS (SELECT 1 FROM member WHERE login_id = 'local-worker-example-owner');

    SELECT id INTO fixture_member_id
    FROM member WHERE login_id = 'local-worker-example-owner' FOR UPDATE;

    IF NOT EXISTS (
        SELECT 1 FROM member WHERE id = fixture_member_id AND role = 'WORKER'
         AND password_hash = '!LOCAL_WORKER_EXAMPLE_LOGIN_DISABLED!'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Fixture login belongs to another account';
    END IF;

    IF EXISTS (
        SELECT 1 FROM platform_link WHERE platform_worker_id = 900000000000
         AND revoked_at IS NULL AND member_id <> fixture_member_id
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Synthetic farm worker ID already linked to another member';
    END IF;

    INSERT INTO platform_link (member_id, platform_worker_id, consent_version, consented_at)
    SELECT fixture_member_id, 900000000000, 'local-worker-examples-v1',
           '2026-06-01 00:00:00'
    WHERE NOT EXISTS (
        SELECT 1 FROM platform_link WHERE member_id = fixture_member_id AND revoked_at IS NULL
    );

    SELECT id, platform_worker_id INTO fixture_link_id, fixture_worker_id
    FROM platform_link WHERE member_id = fixture_member_id AND revoked_at IS NULL FOR UPDATE;

    IF fixture_worker_id IS NULL OR fixture_worker_id <> 900000000000 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing fixture member link uses another worker ID';
    END IF;

    INSERT INTO insurance_product (product_code, name, description, status)
    SELECT 'LOCAL-WORKER-EXAMPLE-CLAIMS', 'Local Worker Example Product',
           'Local historical worker calculation fixtures; not a payment policy', 'ACTIVE'
    WHERE NOT EXISTS (
        SELECT 1 FROM insurance_product WHERE product_code = 'LOCAL-WORKER-EXAMPLE-CLAIMS'
    );

    SELECT id INTO fixture_product_id FROM insurance_product
    WHERE product_code = 'LOCAL-WORKER-EXAMPLE-CLAIMS' FOR UPDATE;

    INSERT INTO product_version (
        product_id, version_no, sales_start_at, terms_text, premium_terms,
        eligible_work_groups_json, station_selection_rule, window_rule,
        index_rules_json, payout_rules_json
    )
    SELECT fixture_product_id, 1, '2026-05-31 15:00:00',
           'Local calculation test terms; no payout policy registered',
           JSON_OBJECT('fixtureKey', 'local-worker-example-claims-v1'),
           JSON_ARRAY('OPEN_FIELD_HARVEST'),
           JSON_OBJECT('type', 'EXACT_EXAMPLE_STATION'),
           JSON_OBJECT('timezone', 'Asia/Seoul', 'start', '08:00', 'end', '17:00'),
           JSON_OBJECT('algorithm', 'FrozenECOD_training_frozen_v1'),
           JSON_OBJECT('fixtureKey', 'local-worker-example-claims-v1')
    WHERE NOT EXISTS (
        SELECT 1 FROM product_version WHERE product_id = fixture_product_id AND version_no = 1
    );

    SELECT id INTO fixture_version_id FROM product_version
    WHERE product_id = fixture_product_id AND version_no = 1 FOR UPDATE;

    IF NOT EXISTS (
        SELECT 1 FROM product_version WHERE id = fixture_version_id
         AND JSON_UNQUOTE(JSON_EXTRACT(payout_rules_json, '$.fixtureKey')) = 'local-worker-example-claims-v1'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Reserved fixture product version belongs to another policy';
    END IF;

    INSERT INTO insurance_contract (
        member_id, product_version_id, terms_accepted,
        accepted_at, coverage_from, coverage_to, status
    )
    SELECT fixture_member_id, fixture_version_id, TRUE,
           '2026-06-01 00:00:00', '2026-05-31 15:00:00', '2027-05-31 15:00:00', 'ACTIVE'
    WHERE NOT EXISTS (
        SELECT 1 FROM insurance_contract
        WHERE member_id = fixture_member_id AND product_version_id = fixture_version_id
    );

    IF (SELECT COUNT(*) FROM insurance_contract
        WHERE member_id = fixture_member_id AND product_version_id = fixture_version_id) <> 1 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Ambiguous fixture contract';
    END IF;

    SELECT id INTO fixture_contract_id FROM insurance_contract
    WHERE member_id = fixture_member_id AND product_version_id = fixture_version_id FOR UPDATE;

    IF NOT EXISTS (
        SELECT 1 FROM insurance_contract WHERE id = fixture_contract_id
         AND status = 'ACTIVE' AND terms_accepted = TRUE
         AND coverage_from <= '2026-07-07 23:00:00'
         AND coverage_to > '2026-08-07 08:00:00'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Fixture contract does not cover all example work';
    END IF;

    UPDATE _worker_claim_examples x
    JOIN weather_station w ON w.provider = 'RDA' AND w.station_code = x.station_code
    SET x.work_snapshot = JSON_OBJECT(
        'assignmentId', x.assignment_id,
        'workerId', fixture_worker_id,
        'confirmedAt', CONCAT(DATE_FORMAT(DATE_SUB(x.work_date, INTERVAL 2 DAY), '%Y-%m-%d'), 'T09:00:00+09:00'),
        'agreedWorkDate', DATE_FORMAT(x.work_date, '%Y-%m-%d'),
        'agreedTimeZone', 'Asia/Seoul',
        'agreedWorkLocation', CONCAT('Local example farm at RDA ', x.station_code),
        'agreedCropCode', 'CABBAGE',
        'agreedWorkTypeCode', 'HARVEST',
        'agreedWorkGroupId', 'OPEN_FIELD_HARVEST',
        'agreedStartAt', CONCAT(DATE_FORMAT(x.work_date, '%Y-%m-%d'), 'T08:00:00+09:00'),
        'agreedEndAt', CONCAT(DATE_FORMAT(x.work_date, '%Y-%m-%d'), 'T17:00:00+09:00'),
        'agreedBreakStartAt', NULL,
        'agreedBreakEndAt', NULL,
        'agreedDailyWage', 142300,
        'agreedLatitude', w.latitude,
        'agreedLongitude', w.longitude
    ),
    x.source_payload = JSON_OBJECT(
        'assignmentId', x.assignment_id,
        'workerId', fixture_worker_id,
        'changeType', 'CANCELLED',
        'reasonCode', 'WEATHER',
        'weatherReasonCode', CASE WHEN x.target_index = 'R1' THEN 'RAIN' ELSE 'HEAT' END,
        'effectiveAt', CONCAT(DATE_FORMAT(x.work_date, '%Y-%m-%d'), 'T07:00:00+09:00')
    );

    -- Refuse to reuse a synthetic assignment already attached to unrelated events.
    IF EXISTS (
        SELECT 1 FROM _worker_claim_examples x
        JOIN platform_work_event e ON e.platform_assignment_id = x.assignment_id
        WHERE e.platform_link_id <> fixture_link_id
           OR e.source_change_id <> x.assignment_id
           OR e.source_version <> 'local-worker-examples-v1'
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Synthetic assignment ID conflicts with existing events';
    END IF;

    INSERT INTO platform_work_event (
        platform_link_id, source_change_id, source_version, platform_assignment_id,
        event_type, reason_code, reason_detail,
        occurred_at, source_updated_at, received_at,
        intake_next_attempt_at, intake_processed_at, intake_result,
        source_payload, work_snapshot
    )
    SELECT fixture_link_id, x.assignment_id, 'local-worker-examples-v1', x.assignment_id,
           'CANCELLED', 'WEATHER', CONCAT('Local weather example: ', x.example_file),
           DATE_SUB(TIMESTAMP(x.work_date, '07:00:00'), INTERVAL 9 HOUR),
           DATE_SUB(TIMESTAMP(x.work_date, '07:00:00'), INTERVAL 9 HOUR), seed_at,
           seed_at, seed_at, 'CREATED', x.source_payload, x.work_snapshot
    FROM _worker_claim_examples x
    WHERE NOT EXISTS (
        SELECT 1 FROM platform_work_event e WHERE e.source_change_id = x.assignment_id
         AND e.source_version = 'local-worker-examples-v1'
    );

    IF EXISTS (
        SELECT 1 FROM _worker_claim_examples x
        JOIN platform_work_event e ON e.source_change_id = x.assignment_id
         AND e.source_version = 'local-worker-examples-v1'
        WHERE e.platform_link_id <> fixture_link_id
           OR e.platform_assignment_id <> x.assignment_id
           OR e.event_type <> 'CANCELLED' OR e.reason_code <> 'WEATHER'
           OR e.occurred_at <> DATE_SUB(TIMESTAMP(x.work_date, '07:00:00'), INTERVAL 9 HOUR)
           OR NOT (e.work_snapshot <=> x.work_snapshot)
           OR NOT (e.source_payload <=> x.source_payload)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing fixture event differs; no event was overwritten';
    END IF;

    INSERT INTO claim_case (
        contract_id, platform_assignment_id, trigger_event_id,
        opened_via, work_snapshot, status, opened_at, updated_at
    )
    SELECT fixture_contract_id, x.assignment_id, e.id,
           'AUTO', x.work_snapshot, 'REVIEWING', seed_at, seed_at
    FROM _worker_claim_examples x
    JOIN platform_work_event e ON e.source_change_id = x.assignment_id
     AND e.source_version = 'local-worker-examples-v1'
    WHERE NOT EXISTS (
        SELECT 1 FROM claim_case c WHERE c.contract_id = fixture_contract_id
         AND c.platform_assignment_id = x.assignment_id
    );

    IF EXISTS (
        SELECT 1 FROM _worker_claim_examples x
        JOIN platform_work_event e ON e.source_change_id = x.assignment_id
         AND e.source_version = 'local-worker-examples-v1'
        JOIN claim_case c ON c.contract_id = fixture_contract_id
         AND c.platform_assignment_id = x.assignment_id
        WHERE c.trigger_event_id <> e.id OR NOT (c.work_snapshot <=> x.work_snapshot)
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing fixture claim evidence differs; no claim was overwritten';
    END IF;

    INSERT INTO claim_weather_station (
        claim_case_id, station_id, distance_meters, selection_rule, selected_at
    )
    SELECT c.id, w.id, 0, 'local-worker-examples-v1', seed_at
    FROM _worker_claim_examples x
    JOIN claim_case c ON c.contract_id = fixture_contract_id
     AND c.platform_assignment_id = x.assignment_id
    JOIN weather_station w ON w.provider = 'RDA' AND w.station_code = x.station_code
    WHERE NOT EXISTS (SELECT 1 FROM claim_weather_station s WHERE s.claim_case_id = c.id);

    IF EXISTS (
        SELECT 1 FROM _worker_claim_examples x
        JOIN claim_case c ON c.contract_id = fixture_contract_id
         AND c.platform_assignment_id = x.assignment_id
        JOIN claim_weather_station s ON s.claim_case_id = c.id
        JOIN weather_station w ON w.id = s.station_id
        WHERE w.provider <> 'RDA' OR w.station_code <> x.station_code
    ) THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing fixture claim selected another station';
    END IF;

    INSERT INTO claim_history (claim_case_id, action, to_status, reason, created_at)
    SELECT c.id, 'AUTO_RECEIVED', 'REVIEWING',
           CONCAT('Local weather example: ', x.example_file), c.opened_at
    FROM _worker_claim_examples x
    JOIN claim_case c ON c.contract_id = fixture_contract_id
     AND c.platform_assignment_id = x.assignment_id
    WHERE NOT EXISTS (
        SELECT 1 FROM claim_history h WHERE h.claim_case_id = c.id AND h.action = 'AUTO_RECEIVED'
    );

    IF (SELECT COUNT(*) FROM claim_case WHERE contract_id = fixture_contract_id
        AND platform_assignment_id BETWEEN 900000000001 AND 900000000006) <> 6 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Expected exactly six example claims';
    END IF;

    COMMIT;
END$$
DELIMITER ;

CALL _local_seed_worker_example_claims();
DROP PROCEDURE _local_seed_worker_example_claims;

-- Use claim_id and a NEW request UUID to call the existing assessment request API.
-- Station selection is already seeded; do not create a second station selection.
SELECT x.example_file, x.target_index, x.expected_percent,
       CASE WHEN x.target_index = 'R1' THEN 'RAIN' ELSE 'HEAT' END AS weather_reason,
       c.id AS claim_id, c.status AS claim_status,
       c.platform_assignment_id AS assignment_id,
       x.work_date, '08:00-17:00 +09:00' AS work_time,
       w.station_code, 'OPEN_FIELD_HARVEST' AS work_group,
       LOWER(UUID()) AS new_request_id
FROM _worker_claim_examples x
JOIN insurance_product p ON p.product_code = 'LOCAL-WORKER-EXAMPLE-CLAIMS'
JOIN product_version v ON v.product_id = p.id AND v.version_no = 1
JOIN member m ON m.login_id = 'local-worker-example-owner'
JOIN insurance_contract i ON i.member_id = m.id AND i.product_version_id = v.id
JOIN claim_case c ON c.contract_id = i.id AND c.platform_assignment_id = x.assignment_id
JOIN claim_weather_station s ON s.claim_case_id = c.id
JOIN weather_station w ON w.id = s.station_id
ORDER BY x.example_file;

DROP TEMPORARY TABLE _worker_claim_source_ids;
DROP TEMPORARY TABLE _worker_claim_examples;
