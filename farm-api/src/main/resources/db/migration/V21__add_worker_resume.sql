-- V19 favorites and V20 worker withdrawal are pending parallel migrations: deploy in order.
CREATE TABLE worker_resume (
 member_id BIGINT NOT NULL PRIMARY KEY,
 summary VARCHAR(800) NOT NULL,
 experience VARCHAR(800) NOT NULL,
 vehicle_ownership VARCHAR(16) NULL,
 resume_version INT NOT NULL,
 updated_at_utc DATETIME(6) NOT NULL,
 CONSTRAINT fk_worker_resume_member FOREIGN KEY (member_id) REFERENCES member(id),
 CONSTRAINT ck_worker_resume_version CHECK (resume_version > 0),
 CONSTRAINT ck_worker_resume_vehicle CHECK (vehicle_ownership IS NULL OR BINARY vehicle_ownership IN (BINARY 'OWNED',BINARY 'NOT_OWNED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
