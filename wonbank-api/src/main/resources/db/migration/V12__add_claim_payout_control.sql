-- 보험금 지급 건별로 현재 허용하는 시도를 관리한다.
-- payout_id는 보험 서버의 insurance_payout.id이며 외부 업무 ID다.
-- 모든 DATETIME은 UTC 기준이다.

CREATE TABLE claim_payout_control (
  id BIGINT NOT NULL AUTO_INCREMENT,

  payout_id BIGINT NOT NULL,

  external_member_id VARCHAR(100)
         CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

  amount BIGINT NOT NULL,

  attempt_number BIGINT NOT NULL DEFAULT 1,

-- 현재 시도에 고정한 수령 동의.
-- 이전 시도 차단 후 다음 시도가 아직 시작되지 않았으면 NULL이다.
  grant_ref CHAR(36)
         CHARACTER SET ascii COLLATE ascii_bin NULL,

  created_at DATETIME(6) NOT NULL,
  updated_at DATETIME(6) NOT NULL,

  version BIGINT NOT NULL DEFAULT 0,

  PRIMARY KEY (id),

  CONSTRAINT uq_claim_payout_control_payout
      UNIQUE (payout_id),

  CONSTRAINT ck_claim_payout_control_payout
      CHECK (payout_id > 0),

  CONSTRAINT ck_claim_payout_control_amount
      CHECK (amount > 0),

  CONSTRAINT ck_claim_payout_control_attempt
      CHECK (attempt_number > 0),

  CONSTRAINT ck_claim_payout_control_version
      CHECK (version >= 0),

  CONSTRAINT ck_claim_payout_control_time
      CHECK (updated_at >= created_at)

) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;