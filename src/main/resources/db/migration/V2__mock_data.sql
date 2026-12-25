-- =============================================================================
-- Flyway Migration: V2__mock_data.sql
-- Project: AutoQuery AI: Self-Healing NL2SQL Engine and Action Gateway
-- Description: Seed dummy accounts and compliance cases.
-- =============================================================================

-- 1. Seed Test Accounts
INSERT INTO accounts (
    id, account_number, account_name, routing_number, account_type,
    currency, balance, available_balance, status, risk_score,
    jurisdiction, tax_identifier
)
VALUES
    ('11111111-1111-1111-1111-111111111101', 'ACC-03P-7712', 'BlueHorizon Shell Holdings Inc', '021001208', 'CHECKING',
     'USD', 490210.00, 490210.00, 'ACTIVE', 94,
     'PA-PANAMA-CITY', 'RUC-2938471-1-29'),
    ('11111111-1111-1111-1111-111111111102', 'ACC-77B-9182', 'Apex Alpha Offshore Capital Ltd', '021000021', 'CORPORATE_TREASURY',
     'USD', 14029418.82, 13850000.00, 'ACTIVE', 78,
     'KY-CAYMAN-ISLANDS', 'TIN-98-4109281'),
    ('11111111-1111-1111-1111-111111111103', 'ACC-63R-6045', 'Kowloon Dragon Intermediary Ltd', '021000089', 'ESCROW',
     'USD', 952040.11, 0.00, 'FROZEN', 98,
     'HK-HONG-KONG', 'BR-78392018'),
    ('11111111-1111-1111-1111-111111111104', 'ACC-12E-8831', 'Titanium Petrochemicals FZE', '071000288', 'CORPORATE_TREASURY',
     'USD', 1840290.45, 1200000.00, 'WATCHLIST', 89,
     'AE-DUBAI-DMCC', 'TRN-1002938471'),
    ('11111111-1111-1111-1111-111111111105', 'ACC-44X-3011', 'Vanguard Merchant Settlement LLC', '121000358', 'CHECKING',
     'USD', 8421902.14, 8421902.14, 'ACTIVE', 24,
     'US-DELAWARE', 'EIN-47-2938401');

-- 2. Seed Compliance Cases
INSERT INTO compliance_cases (
    id, case_reference, account_id, case_type, priority,
    assigned_officer, status, narrative_notes
)
VALUES
    ('44444444-4444-4444-4444-444444444401', 'CASE-2026-001',
     '11111111-1111-1111-1111-111111111101',
     'STRUCTURING_SUSPICION', 'HIGH', 'sarah.jenkins@institutional-bank.com', 'OPEN',
     'High risk score 94 account in PA-PANAMA-CITY flagged for compliance review'),
    ('44444444-4444-4444-4444-444444444402', 'CASE-2026-002',
     '11111111-1111-1111-1111-111111111103',
     'OFAC_SANCTIONS_MATCH', 'CRITICAL', 'sarah.jenkins@institutional-bank.com', 'ESCALATED_SAR',
     'Frozen account in HK-HONG-KONG with risk score 98'),
    ('44444444-4444-4444-4444-444444444403', 'CASE-2026-003',
     '11111111-1111-1111-1111-111111111102',
     'UNUSUAL_JURISDICTION', 'HIGH', 'sarah.jenkins@institutional-bank.com', 'UNDER_INVESTIGATION',
     'High balance offshore account in KY-CAYMAN-ISLANDS under review');