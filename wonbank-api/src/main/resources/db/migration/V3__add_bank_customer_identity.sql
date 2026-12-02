-- 주민등록번호·외국인등록번호 원문은 저장하지 않는다.
-- 기존 고객은 식별번호가 없으므로 NULL을 허용한다.

ALTER TABLE bank_customer
    ADD COLUMN identity_ciphertext VARCHAR(512)
        CHARACTER SET ascii COLLATE ascii_bin NULL
        AFTER identity_type,

    ADD COLUMN identity_hmac CHAR(64)
        CHARACTER SET ascii COLLATE ascii_bin NULL
        AFTER identity_ciphertext,

    ADD UNIQUE KEY uq_bank_customer_identity_hmac (identity_hmac),

    ADD CONSTRAINT ck_bank_customer_identity_storage CHECK (
        (
            identity_ciphertext IS NULL
            AND identity_hmac IS NULL
        )
            OR
        (
            identity_type IS NOT NULL
                AND identity_ciphertext IS NOT NULL
                AND identity_hmac IS NOT NULL
                AND CHAR_LENGTH(TRIM(identity_ciphertext)) > 0
                AND identity_hmac REGEXP '^[0-9a-f]{64}$'
            )
        );