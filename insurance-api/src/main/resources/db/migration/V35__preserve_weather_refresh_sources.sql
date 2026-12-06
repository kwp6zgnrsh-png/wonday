-- 반복 실행해도 기존 회차와 요청 키를 보존한다. 다른 기능의 버전 마이그레이션 순서에 의존하지 않는다.
CREATE TABLE IF NOT EXISTS weather_daily_request (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_date DATE NOT NULL,
    station_code VARCHAR(10) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    observation_date DATE NOT NULL,
    requested_by_member_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    state VARCHAR(16) NOT NULL,
    wait_reason VARCHAR(40),
    last_error_code VARCHAR(64),
    last_job_id BIGINT,
    last_attempt_id BIGINT,
    created_at DATETIME(6) NOT NULL,
    last_checked_at DATETIME(6),
    finished_at DATETIME(6),
    UNIQUE KEY uq_daily_weather_round (run_date, station_code, observation_date),
    UNIQUE KEY uq_daily_weather_key (requested_by_member_id, request_key),
    KEY ix_daily_weather_pending (requested_by_member_id, finished_at, last_checked_at, id),
    FOREIGN KEY (requested_by_member_id) REFERENCES member(id),
    CHECK (state IN ('PENDING','WAITING','SUCCEEDED','FAILED')),
    CHECK ((state IN ('SUCCEEDED','FAILED')) = (finished_at IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Recollection preserves a new immutable source, including identical payloads.
ALTER TABLE weather_collection DROP INDEX uq_weather_source;
ALTER TABLE weather_daily_request
    ADD COLUMN force_refresh BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN source_reused BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE weather_manual_refresh (
    requested_by_member_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    run_date DATE NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (requested_by_member_id, request_key),
    KEY ix_weather_manual_refresh_date (run_date),
    FOREIGN KEY (requested_by_member_id) REFERENCES member (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
