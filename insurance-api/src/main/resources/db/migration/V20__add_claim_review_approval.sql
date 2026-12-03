CREATE TABLE claim_payout_band (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    product_version_id BIGINT NOT NULL,
    work_group_id VARCHAR(64) NOT NULL,
    target_index VARCHAR(2) NOT NULL,
    score_from DECIMAL(20,12) NOT NULL,
    score_to DECIMAL(20,12) NOT NULL,
    amount_krw BIGINT NOT NULL,
    rule_version VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    FOREIGN KEY (product_version_id) REFERENCES product_version(id),
    CHECK (target_index IN ('R1','R2')),
    CHECK (score_from >= 0 AND score_to <= 100 AND score_from < score_to),
    CHECK (amount_krw >= 0),
    KEY ix_payout_band_lookup(product_version_id,work_group_id,target_index,enabled)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE claim_approval (
    claim_case_id BIGINT NOT NULL PRIMARY KEY,
    assessment_id BIGINT NOT NULL,
    payout_band_id BIGINT NOT NULL,
    approved_by BIGINT NOT NULL,
    amount_krw BIGINT NOT NULL,
    decision_snapshot JSON NOT NULL,
    reason TEXT NOT NULL,
    approved_at DATETIME(6) NOT NULL,
    FOREIGN KEY (claim_case_id) REFERENCES claim_case(id),
    FOREIGN KEY (assessment_id,claim_case_id) REFERENCES risk_assessment(id,claim_case_id),
    FOREIGN KEY (payout_band_id) REFERENCES claim_payout_band(id),
    FOREIGN KEY (approved_by) REFERENCES member(id),
    CHECK (amount_krw > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
-- No model result, payout band or payment is seeded.
-- Bands use [score_from, score_to), except score_to=100 also includes score 100.
