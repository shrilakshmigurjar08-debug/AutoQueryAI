-- =============================================================================
-- Flyway Migration: V4__vector_knowledge_base.sql
-- Project: AutoQuery AI: Hybrid RAG + NL2SQL Multi-File Knowledge Base
-- Description: Unstructured Knowledge Base, Document Ingestion, and 
--              Local ONNX MiniLM (384-dim) Vector Storage via pgvector
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Document Registry Table
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS uploaded_documents (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    filename VARCHAR(255) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    file_type VARCHAR(64) NOT NULL, -- 'application/pdf', 'text/csv', 'text/plain'
    file_size BIGINT NOT NULL,
    checksum_sha256 VARCHAR(64) NOT NULL,
    uploaded_by VARCHAR(128) NOT NULL, -- User principal / UPN
    user_role VARCHAR(64) NOT NULL,
    total_chunks INT NOT NULL DEFAULT 0,
    document_category VARCHAR(64) NOT NULL DEFAULT 'KYC_COMPLIANCE' 
        CHECK (document_category IN ('KYC_COMPLIANCE', 'OFAC_ADVISORY', 'BENEFICIAL_OWNERSHIP', 'TRANSACTION_CSV', 'REGULATORY_CIRCULAR')),
    security_classification VARCHAR(32) NOT NULL DEFAULT 'RESTRICTED' 
        CHECK (security_classification IN ('PUBLIC', 'INTERNAL', 'RESTRICTED', 'HIGHLY_CONFIDENTIAL')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- -----------------------------------------------------------------------------
-- 2. Multi-Chunk Vector Embeddings Table (Local ONNX all-MiniLM-L6-v2: 384 dimensions)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS document_vectors (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    document_id UUID NOT NULL REFERENCES uploaded_documents(id) ON DELETE CASCADE,
    chunk_index INT NOT NULL DEFAULT 0,
    content TEXT NOT NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    embedding vector(384) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- -----------------------------------------------------------------------------
-- 3. High-Performance Indexes
-- -----------------------------------------------------------------------------
CREATE INDEX IF NOT EXISTS idx_uploaded_docs_user ON uploaded_documents(uploaded_by);
CREATE INDEX IF NOT EXISTS idx_uploaded_docs_category ON uploaded_documents(document_category);
CREATE INDEX IF NOT EXISTS idx_document_vectors_doc_id ON document_vectors(document_id);
CREATE INDEX IF NOT EXISTS idx_document_vectors_chunk ON document_vectors(document_id, chunk_index);

-- HNSW Cosine Similarity Vector Index
CREATE INDEX IF NOT EXISTS idx_document_vectors_hnsw 
ON document_vectors USING hnsw (embedding vector_cosine_ops);

-- Grant Read-Only AI Role access to query vectors
GRANT SELECT ON TABLE uploaded_documents TO ai_readonly_role;
GRANT SELECT ON TABLE document_vectors TO ai_readonly_role;

-- 4. Knowledge base starts empty; populated dynamically via document ingestion.