-- V18: parallel server search; V19: parallel favorites. Integrate pending migrations in order before deployment.
-- Preserve existing applications, closure links, and allowed reasons. Extend only the final reason CHECK.
ALTER TABLE application
    DROP CHECK ck_application_not_selected_reason,
    ADD CONSTRAINT ck_application_not_selected_reason
        CHECK (not_selected_reason_code IS NULL OR
               (BINARY status = BINARY 'NOT_SELECTED' AND
                BINARY not_selected_reason_code IN
                    (BINARY 'WORK_CANCELLED', BINARY 'RECRUITMENT_CLOSED', BINARY 'WORKER_WITHDRAWN')));
