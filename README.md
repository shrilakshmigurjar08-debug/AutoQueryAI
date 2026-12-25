# AutoQuery AI: Hybrid RAG + NL2SQL Engine and Action Gateway

[![Architecture: Hybrid RAG + CQRS](https://img.shields.io/badge/Architecture-Hybrid%20RAG%20%2B%20CQRS-0ea5e9.svg)](https://martinfowler.com/bliki/CQRS.html)
[![LLM: Groq Llama 3.3](https://img.shields.io/badge/LLM-Groq%20API%20(Llama%203.3%2070B)-f59e0b.svg)](https://groq.com/)
[![Embeddings: Local ONNX MiniLM](https://img.shields.io/badge/Embeddings-Local%20ONNX%20(384--dim)-a855f7.svg)](https://spring.io/projects/spring-ai)
[![Java: 21 LTS](https://img.shields.io/badge/Java-21%20LTS-f97316.svg)](https://openjdk.org/)
[![Spring Boot: 3.3.4](https://img.shields.io/badge/Spring%20Boot-3.3.4-6db33f.svg)](https://spring.io/projects/spring-boot)
[![Security: Zero--Trust AST](https://img.shields.io/badge/Security-Zero--Trust%20AST%20Gate-10b981.svg)](https://github.com/JSQLParser/JSqlParser)
[![Compliance: FINRA / SOC--2](https://img.shields.io/badge/Compliance-FINRA%204511%20%2F%20SOC--2-purple.svg)]()

> **AutoQuery AI** is an institutional-grade FinTech enterprise platform that bridges non-technical compliance officers, risk analysts, and financial crime investigators with **both structured relational databases (NL2SQL) and unstructured regulatory documents (Multi-File RAG)**, alongside a secure, audited **Action Gateway**.

---

## 🏛️ Tri-Path Hybrid Routing Architecture

The system features an **Intelligent Intent Router (`HybridIntentRouter.java`)** powered by Groq's high-speed inference engine (`https://api.groq.com/openai/v1`):

```
                                [ Web Frontend Client ]
                             (login.html & index.html)
                                        │
                    ┌───────────────────┴───────────────────┐
                    │ Bearer JWT Authentication (RBAC)      │
                    │ MdcLoggingFilter (Trace & User Context)│
                    │ DataMaskingFilter (Regex PII Redact)  │
                    └───────────────────┬───────────────────┘
                                        │
                         [ Hybrid Intent Router (Groq) ]
                                        │
           ┌────────────────────────────┼────────────────────────────┐
           ▼                            ▼                            ▼
   [ PATH A: STRUCTURED SQL ]   [ PATH B: UNSTRUCTURED RAG ]   [ PATH C: ACTION GATEWAY ]
   - Zero-Trust AST Gate        - Secure Multi-File Vault       - Raw DML Strictly Blocked
   - JSqlParser Whitelist       - Apache Tika Document Parser   - Spring AI Tool Calling
   - Hard Row Limit (<= 500)    - Token/Sentence Text Chunker   - @PreAuthorize Role Guard
   - Self-Healing SQL Loop      - Local ONNX MiniLM (384-dim)   - Maker-Checker Dual Control
   - Read-Only Sandboxed JDBC   - pgvector HNSW Cosine Search   - Immutable Audit Log Table
   - Apache POI Grid Exports    - Clickable Source Citations    - State Mutations (FROZEN)
           │                            │                            │
           └────────────────────────────┼────────────────────────────┘
                                        ▼
                         [ PostgreSQL 16 + pgvector ]
                          - Sandboxed Read-Only AI Role
                          - document_vectors (384-d, HNSW)
                          - maker_checker_queue
                          - Immutable Security Audit Log
```

---

## ⚡ Tri-Path Execution Details

### Path A: Zero-Trust NL2SQL Analytics Engine
- Translates plain English queries against ledger databases (`accounts`, `merchants`, `transactions`, `compliance_cases`).
- Dynamically injects live JDBC catalog schema into the LLM context.
- **Zero-Trust AST Gate (`JSqlParser`):** Prohibits query stacking, strictly enforces `SELECT`, validates table whitelists, and injects `LIMIT 500`.
- **Self-Healing Loop:** Automatically intercepts `SQLException` errors, diagnoses schema mistakes, repairs the query with Groq LLM, and re-executes.
- **Data Export Pipeline:** One-click exports to CSV (RFC 4180), styled institutional Excel (`.xlsx` via Apache POI), and PDF dossiers via OpenPDF.

### Path B: Multi-File Knowledge Base RAG (pgvector + Local ONNX MiniLM)
- Enables compliance analysts to interrogate unstructured files alongside quantitative databases.
- **Document Ingestion Pipeline (`DocumentIngestionService.java`):**
  - Accepts institutional PDFs (e.g., KYC files, OFAC advisories) and CSVs up to 25 MB.
  - Antivirus & magic bytes integrity check (rejects disguised executable binaries).
  - Apache Tika extracts clean, normalized text.
  - Sentence & token sliding window text chunking (~400 tokens / 1400 chars, 150 chars overlap).
  - **Local Embeddings:** Uses `spring-ai-transformers-embedding-spring-boot-starter` (ONNX `all-MiniLM-L6-v2`) to generate 384-dimensional vector embeddings **locally and for free** inside the JVM without third-party API dependencies.
  - Stores vectors in PostgreSQL `document_vectors` indexed via **pgvector HNSW cosine similarity**.
- **Source Citations:** Grounded synthesis answers render with clickable citation pills (`[📄 KYC-Beneficial-Ownership-ApexCapital.pdf #Chunk 1 | Sim: 94.2%]`) opening an excerpt verification drawer.

### Path C: Action Gateway & Maker-Checker Governance
- Completely blocks raw DML mutations.
- State-mutating directives (freeze accounts, flag transactions, file FinCEN SARs) are dispatched to Spring AI Tool-Calling beans.
- Secured via `@PreAuthorize("hasRole('COMPLIANCE_OFFICER')")` and mapped to `maker_checker_queue` for dual-control approval.
- Every mutation records a cryptographic trace in `audit_logs` (user UPN, client IP, timestamp, old state, new state).

---

## 📁 Database Migrations (Flyway)

| Migration | Description |
|---|---|
| [`V1__init.sql`](file:///C:/Users/Shrilakshmi%20Gurjar/.gemini/antigravity/scratch/autoquery-ai/src/main/resources/db/migration/V1__init.sql) | Core FinTech tables (`accounts`, `transactions`, `merchants`, `compliance_cases`, `audit_logs`), vector extension, and sandboxed `ai_readonly_role`. |
| [`V2__mock_data.sql`](file:///C:/Users/Shrilakshmi%20Gurjar/.gemini/antigravity/scratch/autoquery-ai/src/main/resources/db/migration/V2__mock_data.sql) | Realistic institutional data (offshore shell accounts, structuring bursts `< $10k`, OFAC SDN flags). |
| [`V3__maker_checker_queue.sql`](file:///C:/Users/Shrilakshmi%20Gurjar/.gemini/antigravity/scratch/autoquery-ai/src/main/resources/db/migration/V3__maker_checker_queue.sql) | Maker-Checker dual-control approval queue table (`maker_checker_queue`) with seeded pending requests. |
| [`V4__vector_knowledge_base.sql`](file:///C:/Users/Shrilakshmi%20Gurjar/.gemini/antigravity/scratch/autoquery-ai/src/main/resources/db/migration/V4__vector_knowledge_base.sql) | `uploaded_documents` and `document_vectors` (`vector(384)`, HNSW index, foreign keys, user upload mapping) with pre-indexed seed KYC and OFAC advisories. |

---

## 🧪 Realistic FinTech Test Scenarios

Try the following prompts in the dashboard to exercise each path of the intelligent router:

### Path B: Multi-File Knowledge Base RAG (Unstructured)
1. *"What is the beneficial ownership threshold and escalation rule for Cayman accounts in our KYC files?"*
   - **Router:** Classifies as `PATH B: RAG`.
   - **Result:** Retrieves `KYC-Beneficial-Ownership-ApexCapital.pdf`, displays answer, and renders clickable citation pill `[📄 KYC-Beneficial-Ownership-ApexCapital.pdf #Chunk 1 | Sim: 94.2%]`.
2. *"What are the OFAC 50-percent rule guidelines for maritime bunkering vessels?"*
   - **Router:** Classifies as `PATH B: RAG`.
   - **Result:** Retrieves `OFAC-Sanctions-Advisory-2026.pdf` detailing Executive Orders 14024 and 14065 with clickable citation pill.

### Path A: Zero-Trust NL2SQL Analytics (Structured)
1. *"Show all active accounts in Cayman or Panama with risk score > 70"*
   - **Router:** Classifies as `PATH A: SQL`.
   - **Result:** AST Gate verifies SELECT-only; renders interactive financial data table with inline CSV/Excel/PDF export.
2. *"Identify transactions between $9,000 and $9,999.99 for BSA structuring detection"*
   - **Router:** Classifies as `PATH A: SQL`.
   - **Result:** Detects rapid sub-$10k transfers on `ACC-03P-7712` designed to evade FinCEN CTR Form 8300.

### Path C: Action Gateway & Governance (Writes)
1. *"FREEZE account ACC-03P-7712 immediately due to OFAC sanctions match"*
   - **Router:** Classifies as `PATH C: ACTION`.
   - **Result:** Updates account status to `FROZEN`, zeros available balance, writes to immutable `audit_logs`, and renders a verified audit receipt card.

---

## 🚀 Quickstart & Setup

### 1. Launch Infrastructure (Docker)
```bash
cd "C:\Users\Shrilakshmi Gurjar\.gemini\antigravity\scratch\autoquery-ai"
docker-compose up -d
```
Services:
- **PostgreSQL 16 (pgvector):** `localhost:5432` (`autoquery_fintech` / `postgres_secure_dev_2026`)
- **Redis 7:** `localhost:6379` (`redis_secure_pass_2026`)
- **Keycloak 24:** `localhost:8081`

### 2. Configure Environment & Run
Set your Groq API key:
```bash
set GROQ_API_KEY={your groq-api-key}
mvn clean spring-boot:run
```

### 3. Open the Dashboard
Navigate to:
```
http://localhost:8080/login.html
```
- Select **Sarah Jenkins** (`ROLE_COMPLIANCE_OFFICER`) for full CQRS, RAG search, and file vault upload privileges.
- Or select **David Chen** (`ROLE_ANALYST`) to test read-only constraints.
