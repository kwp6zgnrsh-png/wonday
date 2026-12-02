CREATE TABLE claim_document (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    claim_case_id BIGINT NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(80) NOT NULL,
    file_size BIGINT NOT NULL,
    file_content MEDIUMBLOB NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_claim_document_case FOREIGN KEY (claim_case_id) REFERENCES claim_case(id) ON DELETE CASCADE,
    INDEX idx_claim_document_case (claim_case_id)
);
