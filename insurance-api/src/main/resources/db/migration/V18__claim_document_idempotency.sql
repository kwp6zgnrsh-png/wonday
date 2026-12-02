ALTER TABLE claim_document
    ADD COLUMN request_id CHAR(36) NULL,
    ADD COLUMN content_fingerprint CHAR(64) NULL,
    ADD UNIQUE KEY uq_claim_document_request (claim_case_id, request_id);
