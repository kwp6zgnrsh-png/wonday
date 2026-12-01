-- 원본별 정규화 이력을 보존한다. 기존 관측값은 legacy로 남기고 새 수집본으로 덮어쓰지 않는다.
ALTER TABLE weather_observation
    ADD COLUMN source_collection_id BIGINT NULL,
    ADD COLUMN source_observation_date DATE NULL,
    ADD COLUMN source_observed_at VARCHAR(32) NULL,
    ADD COLUMN normalization_version VARCHAR(32) NOT NULL DEFAULT 'legacy',
    ADD COLUMN value_quality_json JSON NULL,
    ADD COLUMN source_key BIGINT GENERATED ALWAYS AS (IFNULL(source_collection_id, 0)) STORED,
    ADD CONSTRAINT fk_observation_source FOREIGN KEY (source_collection_id) REFERENCES weather_collection(id),
    ADD UNIQUE KEY uq_observation_source_time (station_id, observed_at, source_key, normalization_version),
    ADD KEY ix_observation_source_version (source_collection_id, normalization_version, observed_at);

ALTER TABLE weather_observation DROP INDEX uq_observation_station_time;

CREATE TABLE weather_collection_normalization (
    collection_id BIGINT NOT NULL,
    normalization_version VARCHAR(32) NOT NULL,
    state VARCHAR(16) NOT NULL,
    row_count INT NOT NULL,
    error_code VARCHAR(64) NULL,
    normalized_at DATETIME(6) NOT NULL,
    PRIMARY KEY (collection_id, normalization_version),
    CONSTRAINT fk_normalization_source FOREIGN KEY (collection_id) REFERENCES weather_collection(id),
    CHECK (state IN ('SUCCEEDED', 'FAILED')),
    CHECK (row_count >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
