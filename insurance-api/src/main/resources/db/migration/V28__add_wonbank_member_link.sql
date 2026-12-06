-- 보험 회원별로 원뱅킹에서 확인한 연결 정보를 보관한다.
-- 주민등록번호·외국인등록번호·서버 토큰은 저장하지 않는다.
-- 모든 DATETIME은 UTC 기준이다.

CREATE TABLE wonbank_member_link (
    id BIGINT NOT NULL AUTO_INCREMENT,

    member_id BIGINT NOT NULL,
    wonbank_link_id BIGINT NOT NULL,

    wonbank_customer_ref VARCHAR(36)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    linked_at DATETIME(6) NOT NULL,
    last_verified_at DATETIME(6) NOT NULL,

    PRIMARY KEY (id),

    CONSTRAINT uq_wonbank_link_member
     UNIQUE (member_id),

    CONSTRAINT uq_wonbank_remote_link
     UNIQUE (wonbank_link_id),

    -- 후속 계좌 설정에서 연결 ID와 회원의 소유 관계를
    -- 복합 외래 키로 검증할 수 있도록 한다.
    CONSTRAINT uq_wonbank_link_owner
     UNIQUE (id, member_id),

    CONSTRAINT fk_wonbank_link_member
     FOREIGN KEY (member_id)
         REFERENCES member (id),

    CONSTRAINT ck_wonbank_remote_link_positive
     CHECK (wonbank_link_id > 0),

    CONSTRAINT ck_wonbank_customer_ref
     CHECK (
         wonbank_customer_ref REGEXP
         '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
         ),

    CONSTRAINT ck_wonbank_link_verified_time
     CHECK (last_verified_at >= linked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;