-- Store only allowlisted operational metadata; never request/response bodies or credentials.
CREATE TABLE operator_failure_log (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    occurred_at DATETIME(6) NOT NULL,
    action VARCHAR(48) NOT NULL,
    level VARCHAR(8) NOT NULL,
    target_type VARCHAR(24) NULL,
    target_id BIGINT NULL,
    http_status INT NULL,
    duration_ms BIGINT NULL,
    request_id CHAR(36) NOT NULL,
    path_template VARCHAR(160) NULL,
    KEY ix_operator_failure_time (occurred_at, id),
    CHECK (level IN ('WARN', 'ERROR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
