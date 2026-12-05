-- R__create_weather_daily_requests.sql 이후 실행한다. 회차의 키 교체 이력을 별도로 보존한다.
CREATE TABLE IF NOT EXISTS weather_daily_request_key (
    request_id BIGINT NOT NULL,
    requested_by_member_id BIGINT NOT NULL,
    request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (request_id, requested_by_member_id, request_key),
    FOREIGN KEY (request_id) REFERENCES weather_daily_request(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 기존 자료의 확인 가능한 현재 키를 승계한다. last_attempt_id 재사용은 조회에서 허용한다.
-- 시각만으로 과거 랜덤 재시도 키의 소속을 추정하지 않는다.
INSERT INTO weather_daily_request_key(request_id, requested_by_member_id, request_key)
SELECT id, requested_by_member_id, request_key FROM weather_daily_request
ON DUPLICATE KEY UPDATE request_id=weather_daily_request_key.request_id;
