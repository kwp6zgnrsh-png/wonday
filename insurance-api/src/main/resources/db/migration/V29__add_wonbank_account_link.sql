-- 보험 회원의 용도별 원뱅킹 계좌 설정을 보관한다.
-- 계좌번호 원문·식별번호·서버 토큰은 저장하지 않는다.
-- 모든 DATETIME은 UTC 기준이다.

CREATE TABLE wonbank_account_link (
    id BIGINT NOT NULL AUTO_INCREMENT,

    member_id BIGINT NOT NULL,
    member_link_id BIGINT NOT NULL,

    purpose VARCHAR(32)
     CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    account_ref VARCHAR(36)
     CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    grant_ref VARCHAR(36)
     CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    consent_version VARCHAR(64) NOT NULL,

    expires_at DATETIME(6) NULL,

    linked_at DATETIME(6) NOT NULL,
    verified_at DATETIME(6) NOT NULL,
    unlinked_at DATETIME(6) NULL,

    version BIGINT NOT NULL DEFAULT 0,

    PRIMARY KEY (id),

    -- 회원별로 용도당 설정 한 건을 유지한다.
    CONSTRAINT uq_wonbank_account_member_purpose
    UNIQUE (member_id, purpose),

    -- 계좌 설정과 원뱅킹 회원 연결의 소유자가 같아야 한다.
    CONSTRAINT fk_wonbank_account_member_link
    FOREIGN KEY (member_link_id, member_id)
      REFERENCES wonbank_member_link (id, member_id),

    CONSTRAINT ck_wonbank_account_purpose
    CHECK (
      purpose IN ('PREMIUM_PAYMENT', 'PAYOUT_RECEIVE')
      ),

    CONSTRAINT ck_wonbank_account_ref
    CHECK (
      account_ref REGEXP
      '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      ),

    CONSTRAINT ck_wonbank_account_grant_ref
    CHECK (
      grant_ref REGEXP
      '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
      ),

    CONSTRAINT ck_wonbank_account_consent_version
    CHECK (consent_version = 'v1'),

    CONSTRAINT ck_wonbank_account_expiration
    CHECK (
      expires_at IS NULL
          OR expires_at > verified_at
      ),

    CONSTRAINT ck_wonbank_account_unlinked_time
    CHECK (
      unlinked_at IS NULL
          OR unlinked_at >= linked_at
      ),

    CONSTRAINT ck_wonbank_account_version
    CHECK (version >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;