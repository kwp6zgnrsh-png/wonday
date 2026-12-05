-- 농진청 공식 일 자료에서 검증한 일강수량을 저장한다.
-- observation_date는 한국시간 기준 관측일이다.
-- collected_at은 UTC 기준으로 저장한다.
-- 같은 날짜의 공식 자료가 정정되면 기존 원본도 보존한다.

CREATE TABLE weather_daily_rainfall (
    id BIGINT NOT NULL AUTO_INCREMENT,

    station_id BIGINT NOT NULL,
    observation_date DATE NOT NULL,

    daily_rain_mm DECIMAL(12, 3) NOT NULL,

    payload_sha256 VARCHAR(64)
           CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    payload_pages_json JSON NOT NULL,
    normalization_version VARCHAR(32) NOT NULL,

    collected_at DATETIME(6) NOT NULL,

    PRIMARY KEY (id),

    CONSTRAINT fk_daily_rainfall_station
        FOREIGN KEY (station_id)
            REFERENCES weather_station(id),

    CONSTRAINT uq_daily_rainfall_source
        UNIQUE (
            station_id,
            observation_date,
            payload_sha256,
            normalization_version
        ),

    KEY ix_daily_rainfall_latest (
        station_id,
        observation_date,
        id
    ),

    CONSTRAINT ck_daily_rainfall_nonnegative
        CHECK (daily_rain_mm >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;