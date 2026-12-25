-- =============================================================================
-- Flyway Migration: V1__init.sql
-- Project: AutoQuery AI: Self-Healing NL2SQL Engine and Action Gateway
-- Description: Core FinTech schema, AI audit & chat persistence, vector cache, 
--              and sandboxed read-only AI role.
-- =============================================================================

-- Enable required PostgreSQL extensions
CREATE EXTENSION IF NOT EXISTS "uuid-ossp";
CREATE EXTENSION IF NOT EXISTS "vector";

-- -----------------------------------------------------------------------------
-- 1. FinTech Domain Tables
-- -----------------------------------------------------------------------------

-- Account Entity (Corporate, Treasury, Private Banking)
CREATE TABLE IF NOT EXISTS accounts (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    account_number VARCHAR(32) NOT NULL UNIQUE,
    account_name VARCHAR(128) NOT NULL,
    routing_number VARCHAR(16) NOT NULL,
    account_type VARCHAR(32) NOT NULL CHECK (account_type IN ('CHECKING', 'SAVINGS', 'ESCROW', 'CORPORATE_TREASURY', 'CORRESPONDENT_NOSTRO', 'CORRESPONDENT_VOSTRO')),
    currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    balance NUMERIC(18, 2) NOT NULL DEFAULT 0.00,
    available_balance NUMERIC(18, 2) NOT NULL DEFAULT 0.00,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'FROZEN', 'DORMANT', 'WATCHLIST', 'CLOSED')),
    risk_score INT NOT NULL DEFAULT 10 CHECK (risk_score BETWEEN 0 AND 100),
    jurisdiction VARCHAR(64) NOT NULL DEFAULT 'US-DELAWARE',
    tax_identifier VARCHAR(64) NOT NULL, -- Masked at application layer (e.g., SSN/EIN)
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Merchant Entity
CREATE TABLE IF NOT EXISTS merchants (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    merchant_name VARCHAR(128) NOT NULL,
    mcc VARCHAR(8) NOT NULL, -- Merchant Category Code
    mcc_description VARCHAR(128),
    risk_tier VARCHAR(16) NOT NULL DEFAULT 'LOW' CHECK (risk_tier IN ('LOW', 'MEDIUM', 'HIGH', 'RESTRICTED')),
    country_code VARCHAR(3) NOT NULL DEFAULT 'USA',
    settlement_routing VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- High-Volume Financial Transaction Ledger
CREATE TABLE IF NOT EXISTS transactions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    reference_number VARCHAR(48) NOT NULL UNIQUE,
    source_account_id UUID NOT NULL REFERENCES accounts(id),
    destination_account_id UUID REFERENCES accounts(id),
    merchant_id UUID REFERENCES merchants(id),
    amount NUMERIC(18, 2) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'USD',
    channel VARCHAR(24) NOT NULL CHECK (channel IN ('WIRE_FEDWIRE', 'WIRE_SWIFT', 'ACH', 'SEPA_INSTANT', 'INTERNAL_BOOK', 'CARD_CLEARING')),
    transaction_type VARCHAR(24) NOT NULL CHECK (transaction_type IN ('CREDIT_TRANSFER', 'DEBIT_CLEARING', 'SWIFT_MT103', 'TREASURY_SWAP', 'FEE_ASSESSMENT')),
    status VARCHAR(24) NOT NULL DEFAULT 'SETTLED' CHECK (status IN ('SETTLED', 'PENDING', 'FLAGGED', 'HELD', 'REJECTED')),
    flag_reason TEXT,
    ip_address VARCHAR(45),
    geo_location VARCHAR(64),
    narrative VARCHAR(255) NOT NULL,
    timestamp TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Regulatory Compliance & AML Investigation Cases
CREATE TABLE IF NOT EXISTS compliance_cases (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    case_reference VARCHAR(48) NOT NULL UNIQUE,
    account_id UUID NOT NULL REFERENCES accounts(id),
    transaction_id UUID REFERENCES transactions(id),
    case_type VARCHAR(32) NOT NULL CHECK (case_type IN ('STRUCTURING_SUSPICION', 'OFAC_SANCTIONS_MATCH', 'VELOCITY_ANOMALY', 'UNUSUAL_JURISDICTION', 'LARGE_CASH_DEPOSIT')),
    priority VARCHAR(16) NOT NULL DEFAULT 'HIGH' CHECK (priority IN ('CRITICAL', 'HIGH', 'MEDIUM', 'LOW')),
    assigned_officer VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'UNDER_INVESTIGATION', 'ESCALATED_SAR', 'CLEARED', 'CLOSED')),
    narrative_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Sanctions & PEP Watchlist Register
CREATE TABLE IF NOT EXISTS watchlists (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    entity_name VARCHAR(128) NOT NULL,
    entity_type VARCHAR(24) NOT NULL CHECK (entity_type IN ('INDIVIDUAL', 'CORPORATION', 'VESSEL', 'FINANCIAL_INSTITUTION')),
    list_source VARCHAR(32) NOT NULL CHECK (list_source IN ('OFAC_SDN', 'EU_RESTRICTED', 'UN_SANCTIONS', 'PEP_GLOBAL', 'FINCEN_311')),
    alias_names TEXT,
    match_score INT NOT NULL DEFAULT 85,
    country VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Immutable Security & Action Gateway Audit Log
CREATE TABLE IF NOT EXISTS audit_logs (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    trace_id VARCHAR(64) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    user_role VARCHAR(64) NOT NULL,
    action VARCHAR(64) NOT NULL, -- e.g. 'FREEZE_ACCOUNT', 'FLAG_TRANSACTION', 'GENERATE_SAR', 'EXECUTE_QUERY'
    target_entity_type VARCHAR(32) NOT NULL,
    target_entity_id VARCHAR(64) NOT NULL,
    client_ip VARCHAR(45) NOT NULL,
    payload_summary JSONB NOT NULL,
    executed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- -----------------------------------------------------------------------------
-- 2. AutoQuery AI Application & Persistence Tables
-- -----------------------------------------------------------------------------

-- Chat Sessions (Investigation Threads)
CREATE TABLE IF NOT EXISTS chat_sessions (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    title VARCHAR(255) NOT NULL,
    user_id VARCHAR(64) NOT NULL,
    user_role VARCHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Chat Messages (Investigation Exchanges, SQL, Results & Audit Steps)
CREATE TABLE IF NOT EXISTS chat_messages (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    session_id UUID NOT NULL REFERENCES chat_sessions(id) ON DELETE CASCADE,
    sender VARCHAR(16) NOT NULL CHECK (sender IN ('USER', 'AI', 'SYSTEM')),
    content TEXT NOT NULL,
    sql_query TEXT,
    execution_time_ms INT,
    result_row_count INT,
    healed_attempts INT DEFAULT 0,
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Semantic Vector Cache for Natural Language Prompts
CREATE TABLE IF NOT EXISTS semantic_query_cache (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    prompt_hash VARCHAR(64) NOT NULL UNIQUE,
    natural_prompt TEXT NOT NULL,
    generated_sql TEXT NOT NULL,
    embedding vector(1536), -- Standard OpenAI / Ollama dimension
    execution_count INT NOT NULL DEFAULT 1,
    last_hit_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- -----------------------------------------------------------------------------
-- 3. High-Performance Indexes
-- -----------------------------------------------------------------------------

CREATE INDEX IF NOT EXISTS idx_accounts_status ON accounts(status);
CREATE INDEX IF NOT EXISTS idx_accounts_risk_score ON accounts(risk_score DESC);
CREATE INDEX IF NOT EXISTS idx_accounts_jurisdiction ON accounts(jurisdiction);

CREATE INDEX IF NOT EXISTS idx_transactions_timestamp ON transactions(timestamp DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_source ON transactions(source_account_id);
CREATE INDEX IF NOT EXISTS idx_transactions_destination ON transactions(destination_account_id);
CREATE INDEX IF NOT EXISTS idx_transactions_status ON transactions(status);
CREATE INDEX IF NOT EXISTS idx_transactions_amount ON transactions(amount DESC);
CREATE INDEX IF NOT EXISTS idx_transactions_channel ON transactions(channel);

CREATE INDEX IF NOT EXISTS idx_compliance_status ON compliance_cases(status);
CREATE INDEX IF NOT EXISTS idx_compliance_account ON compliance_cases(account_id);
CREATE INDEX IF NOT EXISTS idx_compliance_priority ON compliance_cases(priority);

CREATE INDEX IF NOT EXISTS idx_audit_logs_trace ON audit_logs(trace_id);
CREATE INDEX IF NOT EXISTS idx_audit_logs_user ON audit_logs(user_id);
CREATE INDEX IF NOT EXISTS idx_audit_logs_action ON audit_logs(action);

CREATE INDEX IF NOT EXISTS idx_chat_messages_session ON chat_messages(session_id, created_at ASC);

-- HNSW Cosine Similarity Index for pgvector Semantic Cache
CREATE INDEX IF NOT EXISTS idx_semantic_cache_vector 
ON semantic_query_cache USING hnsw (embedding vector_cosine_ops);

-- -----------------------------------------------------------------------------
-- 4. Sandboxed Read-Only AI Role Configuration
-- -----------------------------------------------------------------------------

DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_catalog.pg_roles WHERE rolname = 'ai_readonly_role') THEN
        CREATE ROLE ai_readonly_role WITH LOGIN PASSWORD 'ai_readonly_secret_pass';
    END IF;
END
$$;

-- Enforce strict read-only guarantees on database connection
ALTER ROLE ai_readonly_role SET default_transaction_read_only = on;
ALTER ROLE ai_readonly_role SET statement_timeout = '15s';

-- Grant connection and schema usage
GRANT CONNECT ON DATABASE autoquery_fintech TO ai_readonly_role;
GRANT USAGE ON SCHEMA public TO ai_readonly_role;

-- Grant SELECT ONLY on analytics-accessible tables
GRANT SELECT ON TABLE accounts TO ai_readonly_role;
GRANT SELECT ON TABLE merchants TO ai_readonly_role;
GRANT SELECT ON TABLE transactions TO ai_readonly_role;
GRANT SELECT ON TABLE compliance_cases TO ai_readonly_role;
GRANT SELECT ON TABLE watchlists TO ai_readonly_role;

-- Explicitly revoke any destructive privileges
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER ON ALL TABLES IN SCHEMA public FROM ai_readonly_role;
REVOKE CREATE ON SCHEMA public FROM ai_readonly_role;
