    -- 원뱅킹 회원 연결과 계좌 설정의 소유 회원이 같음을
    -- 복합 외래 키로 보장하기 위한 참조 키다.
ALTER TABLE wonbank_member_link
    ADD CONSTRAINT uq_wonbank_member_link_id_member
    UNIQUE (id, member_id);


    -- 농업 회원의 급여 출금·수령 동의 설정.
    -- 계좌번호 원문·인증번호·식별번호·서버 토큰은 저장하지 않는다.
    -- 시각은 UTC DATETIME(6)으로 저장한다.
    CREATE TABLE wonbank_account_link (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,

    member_id BIGINT NOT NULL,
    member_link_id BIGINT NOT NULL,

    purpose VARCHAR(32)
         CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    account_ref CHAR(36)
         CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    grant_ref CHAR(36)
         CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    consent_version VARCHAR(64)
         CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    expires_at DATETIME(6) NULL,

    linked_at DATETIME(6) NOT NULL,
    verified_at DATETIME(6) NOT NULL,
    unlinked_at DATETIME(6) NULL,

    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT uq_wonbank_account_member_purpose
      UNIQUE (member_id, purpose),

    CONSTRAINT fk_wonbank_account_member_link
      FOREIGN KEY (member_link_id, member_id)
          REFERENCES wonbank_member_link (id, member_id),

    CONSTRAINT ck_wonbank_account_purpose
      CHECK (
          purpose IN ('SALARY_PAYMENT', 'SALARY_RECEIVE')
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
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;