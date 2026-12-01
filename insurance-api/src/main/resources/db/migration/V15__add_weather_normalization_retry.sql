-- 저장 트랜잭션이 롤백되어도 재시도 순서를 보존한다.
-- 원본 행의 잠금 때문에 실패한 뒤에도 기록할 수 있도록 원본에 대한 FK 잠금은 걸지 않는다.
CREATE TABLE weather_normalization_retry (
    collection_id BIGINT NOT NULL,
    normalization_version VARCHAR(32) NOT NULL,
    attempt_count INT NOT NULL DEFAULT 0,
    storage_failure_count INT NOT NULL DEFAULT 0,
    last_attempt_at DATETIME(6),
    next_attempt_at DATETIME(6),
    last_error_code VARCHAR(64),
    completed_at DATETIME(6),
    PRIMARY KEY (collection_id, normalization_version),
    KEY ix_normalization_retry_due (normalization_version, next_attempt_at, collection_id),
    CHECK (attempt_count >= 0 AND storage_failure_count >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
