-- Keep UTC failure time separately from creation/publication; old unknown times stay NULL.
ALTER TABLE outbox_event
    ADD COLUMN last_failed_at DATETIME(6) NULL;
