-- 실제 암호화 키는 저장하지 않는다.
-- verification_value는 해당 키로 고정 문자열을 HMAC 계산한 검증값이다.
-- created_at은 기존 저장 규칙에 따라 UTC DATETIME(6)을 사용한다.

CREATE TABLE bank_crypto_key_registry(
    key_purpose VARCHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    verification_value CHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    created_at  DATETIME(6) NOT NULL,

    PRIMARY KEY (key_purpose),

    CONSTRAINT ck_bank_crypto_key_registry_purpose CHECK (
        CHAR_LENGTH(TRIM(key_purpose)) > 0
    ),

    CONSTRAINT ck_bank_crypto_key_registry_value CHECK (
        verification_value REGEXP '^[0-9a-f]{64}$'
    )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci;