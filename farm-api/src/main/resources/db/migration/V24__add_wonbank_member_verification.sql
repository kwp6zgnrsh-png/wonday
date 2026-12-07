-- 시각은 UTC DATETIME(6)으로 저장하고 API에서는 GMT+9로 표현한다.
-- 인증번호, 주민·외국인등록번호, 계좌번호 원문은 저장하지 않는다.

CREATE TABLE wonbank_one_won_verification (
          id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,

          member_id BIGINT NOT NULL,

-- 농업 내부에서 인증 요청을 식별하는 UUID.
          request_ref CHAR(36)
                 CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

-- 원뱅킹에 재전송할 때도 같은 키를 사용한다.
          start_request_key VARCHAR(100)
                 CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

-- 같은 요청 키에 다른 입력을 사용하는 것을 막기 위한 HMAC.
          start_request_hmac CHAR(64)
                 CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

-- 원뱅킹 인증 시작 성공 응답을 받은 뒤 저장한다.
          verification_ref CHAR(36)
                 CHARACTER SET ascii COLLATE ascii_bin NULL,

          status VARCHAR(16)
                 CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

-- 원뱅킹이 반환한 생성·만료 시각.
          verification_created_at DATETIME(6) NULL,
          expires_at DATETIME(6) NULL,

-- 인증 완료 응답에서만 채운다.
          wonbank_link_id BIGINT NULL,

          verified_account_ref CHAR(36)
                 CHARACTER SET ascii COLLATE ascii_bin NULL,

          verified_at DATETIME(6) NULL,

-- 농업 DB에 기록한 시각.
          created_at DATETIME(6) NOT NULL,
          updated_at DATETIME(6) NOT NULL,

          version BIGINT NOT NULL DEFAULT 0,

-- 시작 결과가 불명확한 요청도 진행 중으로 취급한다.
          active_member_id BIGINT GENERATED ALWAYS AS (
              CASE
                  WHEN status IN ('STARTING', 'PENDING') THEN member_id
                  ELSE NULL
                  END
              ) STORED,

          CONSTRAINT fk_wonbank_verification_member
              FOREIGN KEY (member_id) REFERENCES member (id),

          CONSTRAINT uq_wonbank_verification_request
              UNIQUE (request_ref),

          CONSTRAINT uq_wonbank_verification_start_key
              UNIQUE (start_request_key),

          CONSTRAINT uq_wonbank_verification_remote_ref
              UNIQUE (verification_ref),

          CONSTRAINT uq_wonbank_verification_active_member
              UNIQUE (active_member_id),

          CONSTRAINT ck_wonbank_verification_status
              CHECK (
                  status IN (
                             'STARTING',
                             'PENDING',
                             'VERIFIED',
                             'EXPIRED',
                             'LOCKED',
                             'REJECTED'
                      )
                  ),

          CONSTRAINT ck_wonbank_verification_remote_time
              CHECK (
                  (
                      verification_ref IS NULL
                          AND verification_created_at IS NULL
                          AND expires_at IS NULL
                      )
                      OR
                  (
                      verification_ref IS NOT NULL
                          AND verification_created_at IS NOT NULL
                          AND expires_at IS NOT NULL
                          AND expires_at > verification_created_at
                      )
                  ),

          CONSTRAINT ck_wonbank_verification_started
              CHECK (
                  status NOT IN ('PENDING', 'VERIFIED', 'EXPIRED', 'LOCKED')
                      OR verification_ref IS NOT NULL
                  ),

          CONSTRAINT ck_wonbank_verification_result
              CHECK (
                  (
                      status = 'VERIFIED'
                          AND wonbank_link_id IS NOT NULL
                          AND wonbank_link_id > 0
                          AND verified_account_ref IS NOT NULL
                          AND verified_at IS NOT NULL
                      )
                      OR
                  (
                      status <> 'VERIFIED'
                          AND wonbank_link_id IS NULL
                          AND verified_account_ref IS NULL
                          AND verified_at IS NULL
                      )
                  ),

          CONSTRAINT ck_wonbank_verification_version
              CHECK (version >= 0),

          CONSTRAINT ck_wonbank_verification_time
              CHECK (updated_at >= created_at),

          INDEX ix_wonbank_verification_member (member_id, id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;


CREATE TABLE wonbank_member_link (
 id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,

 member_id BIGINT NOT NULL,

-- 원뱅킹 DB에 있는 외부 회원 연결 ID.
 wonbank_link_id BIGINT NOT NULL,

-- 마지막 1원 인증을 완료한 계좌.
 verified_account_ref CHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

 linked_at DATETIME(6) NOT NULL,
 last_verified_at DATETIME(6) NOT NULL,

 version BIGINT NOT NULL DEFAULT 0,

 CONSTRAINT fk_wonbank_member_link_member
     FOREIGN KEY (member_id) REFERENCES member (id),

 CONSTRAINT uq_wonbank_member_link_member
     UNIQUE (member_id),

 CONSTRAINT uq_wonbank_member_link_remote
     UNIQUE (wonbank_link_id),

 CONSTRAINT ck_wonbank_member_link_remote
     CHECK (wonbank_link_id > 0),

 CONSTRAINT ck_wonbank_member_link_version
     CHECK (version >= 0),

 CONSTRAINT ck_wonbank_member_link_time
     CHECK (last_verified_at >= linked_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4;