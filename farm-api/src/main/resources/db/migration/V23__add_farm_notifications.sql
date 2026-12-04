-- V20 지원 취소, V21 이력서, V22 맞춤 설정 다음에 적용한다. 기존 사건은 소급 생성하지 않는다.
CREATE TABLE farm_notification (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
 recipient_id BIGINT NOT NULL,
 recipient_role VARCHAR(16) NOT NULL,
 event_key VARCHAR(160) NOT NULL,
 kind VARCHAR(32) NOT NULL,
 application_id BIGINT NOT NULL,
 job_posting_id BIGINT NOT NULL,
 work_schedule_id BIGINT NOT NULL,
 title VARCHAR(255) NOT NULL,
 worker_name VARCHAR(255) NULL,
 work_date DATE NOT NULL,
 occurred_at_utc DATETIME(6) NOT NULL,
 read_at_utc DATETIME(6) NULL,
 CONSTRAINT fk_farm_notification_member FOREIGN KEY(recipient_id) REFERENCES member(id),
 CONSTRAINT uq_farm_notification_event UNIQUE(recipient_id,recipient_role,event_key),
 CONSTRAINT ck_farm_notification_role CHECK(recipient_role IN ('WORKER','EMPLOYER')),
 INDEX ix_farm_notification_page(recipient_id,recipient_role,id),
 INDEX ix_farm_notification_unread(recipient_id,recipient_role,read_at_utc,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
