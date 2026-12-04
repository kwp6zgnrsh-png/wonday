-- 모든 DATETIME(6)은 UTC·마이크로초 기준으로 저장한다.
-- 기존 V1은 변경하지 않는다.

-- 알림의 원장이 실제 거래·계좌와 일치하는지 검증하기 위한 참조 키.
ALTER TABLE bank_entry
    ADD UNIQUE KEY uq_bank_entry_notification (
        id,
        transaction_id,
        account_id
    );

-- 알림의 outbox 이벤트가 실제 거래와 일치하는지 검증하기 위한 참조 키.
ALTER TABLE outbox_event
    ADD UNIQUE KEY uq_outbox_event_transaction (
        id,
        transaction_id
    );

CREATE TABLE bank_notification (
    id BIGINT NOT NULL AUTO_INCREMENT,

    notification_ref CHAR(36)
          CHARACTER SET ascii COLLATE ascii_bin NOT NULL,

    customer_id BIGINT NOT NULL,
    account_id BIGINT NOT NULL,
    transaction_id BIGINT NOT NULL,
    entry_id BIGINT NOT NULL,
    outbox_event_id BIGINT NOT NULL,

    created_at DATETIME(6) NOT NULL,
    read_at DATETIME(6) NULL,

    PRIMARY KEY (id),

    UNIQUE KEY uq_bank_notification_ref (
        notification_ref
    ),

    -- 같은 이벤트를 재처리해도 같은 입출금 알림을 중복 생성하지 않는다.
   UNIQUE KEY uq_bank_notification_event_entry (
    outbox_event_id,
    entry_id
   ),

    KEY ix_bank_notification_customer (
        customer_id,
        id
    ),

    KEY ix_bank_notification_unread (
        customer_id,
        read_at,
        id
    ),

   KEY ix_bank_notification_owner (
       account_id,
       customer_id
   ),

   KEY ix_bank_notification_entry (
       entry_id,
       transaction_id,
       account_id
    ),

   KEY ix_bank_notification_event (
       outbox_event_id,
       transaction_id
   ),

    -- 알림을 받는 고객이 해당 계좌의 소유자인지 검증한다.
   CONSTRAINT fk_bank_notification_owner
       FOREIGN KEY (account_id, customer_id)
           REFERENCES bank_account (id, customer_id),

-- 원장의 거래·계좌가 알림의 거래·계좌와 일치해야 한다.
   CONSTRAINT fk_bank_notification_entry
       FOREIGN KEY (entry_id, transaction_id, account_id)
           REFERENCES bank_entry (id, transaction_id, account_id),

-- 이벤트의 거래와 알림의 거래가 일치해야 한다.
   CONSTRAINT fk_bank_notification_event
       FOREIGN KEY (outbox_event_id, transaction_id)
           REFERENCES outbox_event (id, transaction_id),

   CONSTRAINT ck_bank_notification_time CHECK (
       read_at IS NULL OR read_at >= created_at
    )
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci;