CREATE TABLE weather_manual_run (
    run_date DATE NOT NULL PRIMARY KEY,
    requested_by_member_id BIGINT NOT NULL,
    requested_at DATETIME(6) NOT NULL,
    FOREIGN KEY (requested_by_member_id) REFERENCES member(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
