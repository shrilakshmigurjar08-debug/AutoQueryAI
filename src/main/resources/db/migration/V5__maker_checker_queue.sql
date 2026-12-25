-- =============================================================================
-- Flyway Migration: V5__maker_checker_queue.sql
-- Project: AutoQuery AI: Self-Healing NL2SQL Engine and Action Gateway
-- Description: Maker-Checker Workflow for User Access Requests and Data Intake Ingestion
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. User Access Requests Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS user_requests (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    email VARCHAR(255) NOT NULL,
    full_name VARCHAR(255) NOT NULL,
    requested_role VARCHAR(64) NOT NULL CHECK (requested_role IN ('ROLE_COMPLIANCE_OFFICER', 'ROLE_ANALYST', 'ROLE_AUDITOR', 'ROLE_ADMIN_OVERSIGHT')),
    justification TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED')),
    reviewed_by VARCHAR(128),
    review_notes TEXT,
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_user_requests_status ON user_requests(status);
CREATE INDEX IF NOT EXISTS idx_user_requests_email ON user_requests(email);
CREATE INDEX IF NOT EXISTS idx_user_requests_created ON user_requests(created_at DESC);

-- -----------------------------------------------------------------------------
-- 2. Data Intake Ingestion Queue Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS data_intake_queue (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    submitter_id VARCHAR(128) NOT NULL,
    filename VARCHAR(255) NOT NULL,
    category VARCHAR(64) NOT NULL CHECK (category IN ('KYC_COMPLIANCE', 'OFAC_ADVISORY', 'BENEFICIAL_OWNERSHIP', 'TRANSACTION_CSV', 'REGULATORY_CIRCULAR')),
    file_payload BYTEA,
    file_type VARCHAR(64) NOT NULL DEFAULT 'application/pdf',
    file_size BIGINT NOT NULL DEFAULT 0,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_REVIEW' CHECK (status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED', 'INGESTED')),
    admin_notes TEXT,
    reviewed_by VARCHAR(128),
    reviewed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_data_intake_status ON data_intake_queue(status);
CREATE INDEX IF NOT EXISTS idx_data_intake_submitter ON data_intake_queue(submitter_id);
CREATE INDEX IF NOT EXISTS idx_data_intake_category ON data_intake_queue(category);
CREATE INDEX IF NOT EXISTS idx_data_intake_created ON data_intake_queue(created_at DESC);

-- Grant Read-Only AI Role access
GRANT SELECT ON TABLE user_requests TO ai_readonly_role;
GRANT SELECT ON TABLE data_intake_queue TO ai_readonly_role;

-- 3. Seed Dummy User Access Requests & Data Intake Records
INSERT INTO user_requests (
    id, email, full_name, requested_role, justification, status
)
VALUES
    ('88888888-8888-8888-8888-888888888801', 'junior.analyst@institutional-bank.com', 'Maya Lin',
     'ROLE_ANALYST', 'Requesting read-only analyst access for AML case triage and CTR verification', 'PENDING_APPROVAL');

INSERT INTO data_intake_queue (
    id, submitter_id, filename, category, file_type, file_size, status, admin_notes
)
VALUES
    ('99999999-9999-9999-9999-999999999901', 'analyst.demo@institutional-bank.com',
     'compliance_accounts_test_cases_2.csv', 'KYC_COMPLIANCE', 'text/csv', 309,
     'INGESTED', 'Seeded test CSV intake record for compliance demonstration'),
    ('99999999-9999-9999-9999-999999999902', 'analyst.demo@institutional-bank.com',
     'OFAC-50-Percent-Rule_2.pdf', 'OFAC_ADVISORY', 'application/pdf', 147251,
     'PENDING_REVIEW', 'Pending Admin intake verification for OFAC 50% rule advisory');