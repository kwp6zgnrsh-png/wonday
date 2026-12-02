CREATE TABLE member_consent_draft (
    member_id BIGINT NOT NULL PRIMARY KEY,
    draft_version VARCHAR(80) NOT NULL,
    choices_json JSON NOT NULL,
    saved_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_consent_draft_member FOREIGN KEY (member_id) REFERENCES member(id) ON DELETE CASCADE
);
