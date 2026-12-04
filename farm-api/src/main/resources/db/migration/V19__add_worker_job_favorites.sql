-- V18 is reserved by the parallel job-search/region work. Deploy both in version order.
CREATE TABLE worker_job_favorite (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 worker_id BIGINT NOT NULL,
 job_posting_id BIGINT NOT NULL,
 active BOOLEAN NOT NULL,
 favorite_version BIGINT NOT NULL,
 favorited_at_utc DATETIME(6) NOT NULL,
 updated_at_utc DATETIME(6) NOT NULL,
 UNIQUE KEY uq_worker_job_favorite (worker_id, job_posting_id),
 INDEX ix_worker_job_favorite_page (worker_id, active, favorited_at_utc, id),
 CONSTRAINT ck_favorite_active CHECK (active IN (0,1)),
 CONSTRAINT ck_favorite_version CHECK (favorite_version > 0),
 FOREIGN KEY (worker_id) REFERENCES member(id),
 FOREIGN KEY (job_posting_id) REFERENCES job_posting(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE worker_job_favorite_receipt (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 worker_id BIGINT NOT NULL,
 request_key CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 request_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
 response_payload TEXT NOT NULL,
 UNIQUE KEY uq_worker_favorite_receipt_key (worker_id, request_key),
 FOREIGN KEY (worker_id) REFERENCES member(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
