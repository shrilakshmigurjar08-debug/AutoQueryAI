-- =============================================================================
-- Flyway Migration: V3__maker_checker_queue.sql
-- Project: AutoQuery AI: Self-Healing NL2SQL Engine and Action Gateway
-- Description: Governance, Admin Oversight & Maker-Checker Dual-Control Approval Queue
-- =============================================================================

CREATE TABLE IF NOT EXISTS maker_checker_queue (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    action_type VARCHAR(64) NOT NULL CHECK (action_type IN ('FREEZE_ACCOUNT', 'UNFREEZE_ACCOUNT', 'FLAG_TRANSACTION', 'GENERATE_SAR', 'ADJUST_LIMIT')),
    target_entity_type VARCHAR(32) NOT NULL CHECK (target_entity_type IN ('ACCOUNT', 'TRANSACTION', 'MERCHANT', 'COMPLIANCE_CASE')),
    target_entity_id VARCHAR(64) NOT NULL,
    maker_user_id VARCHAR(128) NOT NULL,
    maker_role VARCHAR(64) NOT NULL,
    maker_notes TEXT,
    payload JSONB NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'EXECUTED', 'CANCELLED')),
    checker_user_id VARCHAR(128),
    checker_role VARCHAR(64),
    checker_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    reviewed_at TIMESTAMPTZ
);

CREATE INDEX IF NOT EXISTS idx_mc_queue_status ON maker_checker_queue(status);
CREATE INDEX IF NOT EXISTS idx_mc_queue_maker ON maker_checker_queue(maker_user_id);
CREATE INDEX IF NOT EXISTS idx_mc_queue_target ON maker_checker_queue(target_entity_type, target_entity_id);

-- Seed Maker-Checker Queue dummy items
INSERT INTO maker_checker_queue (
    id, action_type, target_entity_type, target_entity_id,
    maker_user_id, maker_role, maker_notes, payload, status
)
VALUES
    ('77777777-7777-7777-7777-777777777701', 'FREEZE_ACCOUNT', 'ACCOUNT', 'ACC-03P-7712',
     'analyst.demo@institutional-bank.com', 'ROLE_ANALYST',
     'Freeze high-risk account ACC-03P-7712 due to structuring anomaly (3 wires <$10k)',
     '{"account_number": "ACC-03P-7712", "reason": "Structuring suspicion and risk score 94 in PA-PANAMA-CITY"}'::jsonb,
     'PENDING_APPROVAL'),
    ('77777777-7777-7777-7777-777777777702', 'GENERATE_SAR', 'COMPLIANCE_CASE', 'CASE-2026-001',
     'analyst.demo@institutional-bank.com', 'ROLE_ANALYST',
     'Generate FinCEN SAR for CASE-2026-001 structuring activity',
     '{"case_reference": "CASE-2026-001", "account_number": "ACC-03P-7712", "total_structured_amount": 29760.00}'::jsonb,
     'PENDING_APPROVAL');