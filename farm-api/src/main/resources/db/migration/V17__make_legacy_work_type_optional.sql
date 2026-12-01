-- 신규 공고는 작업군만 사용한다. 기존 값과 기존 약정을 변경하거나 소급 보완하지 않는다.
ALTER TABLE job_posting MODIFY COLUMN work_type_code VARCHAR(40) NULL;
ALTER TABLE work_schedule_revision MODIFY COLUMN work_type_code VARCHAR(40) NULL;
ALTER TABLE work_assignment MODIFY COLUMN agreed_work_type_code VARCHAR(40) NULL;
