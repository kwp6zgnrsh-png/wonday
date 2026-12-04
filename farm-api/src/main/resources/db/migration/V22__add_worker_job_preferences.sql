-- V20 지원 취소·V21 이력서는 별도 작업이므로 버전 번호를 재사용하지 않는다.
CREATE TABLE worker_job_preferences (
 member_id BIGINT NOT NULL PRIMARY KEY,
 region_codes TEXT NOT NULL,
 crop_codes TEXT NOT NULL,
 work_group_ids VARCHAR(255) NOT NULL,
 version INT NOT NULL,
 updated_at_utc DATETIME(6) NOT NULL,
 CONSTRAINT fk_job_preferences_member FOREIGN KEY (member_id) REFERENCES member(id),
 CONSTRAINT ck_job_preferences_version CHECK (version >= 1)
);
