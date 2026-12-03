-- 기존 주소·좌표·약정·조건 버전은 추측해서 갱신하지 않는다.
ALTER TABLE job_posting
    ADD COLUMN province_code VARCHAR(2) NULL,
    ADD COLUMN district_code VARCHAR(5) NULL,
    ADD COLUMN search_region_version INT NOT NULL DEFAULT 0,
    ADD COLUMN search_region_confirmed_at DATETIME(6) NULL,
    ADD COLUMN search_region_source VARCHAR(24) NULL,
    ADD CONSTRAINT ck_job_search_region_pair CHECK (
        (province_code IS NULL AND district_code IS NULL)
        OR (province_code IS NOT NULL AND district_code IS NOT NULL AND LEFT(district_code, 2) = province_code)
    );
CREATE INDEX ix_job_posting_search_region ON job_posting (province_code, district_code, id);
CREATE INDEX ix_job_posting_search_group ON job_posting (work_group_id, crop_code, id);
