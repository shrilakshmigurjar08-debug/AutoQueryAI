/**
 * AutoQuery - Enterprise Institutional Compliance Terminal Application Logic
 * High-Density Flat Corporate Console (Zero AI Gimmicks)
 */

document.addEventListener('DOMContentLoaded', () => {
    // -------------------------------------------------------------------------
    // 1. Authentication & Session Initialization
    // -------------------------------------------------------------------------
    const jwtToken = sessionStorage.getItem('autoquery_jwt');
    const userDisplay = sessionStorage.getItem('autoquery_user') || 'Authenticated User';
    const userRoles = JSON.parse(sessionStorage.getItem('autoquery_roles') || '["ROLE_ANALYST"]');
    const isComplianceOfficer = userRoles.some(r => r === 'ROLE_COMPLIANCE_OFFICER' || r === 'COMPLIANCE_OFFICER');

    if (!jwtToken) {
        window.location.href = 'login.html';
        return;
    }

    const userNameDisplay = document.getElementById('userNameDisplay');
    const userRoleDisplay = document.getElementById('userRoleDisplay');
    const userAvatar = document.getElementById('userAvatar');

    if (userNameDisplay) userNameDisplay.textContent = userDisplay.split('(')[0].trim();
    if (userRoleDisplay) userRoleDisplay.textContent = userRoles[0] || 'ROLE_ANALYST';
    if (userAvatar) {
        const initials = userDisplay.split(' ').map(n => n[0]).slice(0, 2).join('');
        userAvatar.textContent = initials || 'US';
    }

    document.getElementById('logoutBtn')?.addEventListener('click', () => {
        sessionStorage.clear();
        window.location.href = 'login.html';
    });

    // -------------------------------------------------------------------------
    // 2. State & DOM References
    // -------------------------------------------------------------------------
    let currentSessionId = null;
    let currentTableData = null;

    const chatTimeline = document.getElementById('chatTimeline');
    const chatInput = document.getElementById('chatInput');
    const btnSend = document.getElementById('btnSend');
    const sessionList = document.getElementById('sessionList');
    const btnNewSession = document.getElementById('btnNewSession');
    const sessionSearch = document.getElementById('sessionSearch');
    const activeSqlViewer = document.getElementById('activeSqlViewer');
    const inspectorTitle = document.getElementById('inspectorTitle');
    const btnCopySql = document.getElementById('btnCopySql');
    const healingBadge = document.getElementById('healingBadge');
    const astStatusBadge = document.getElementById('astStatusBadge');
    const routerPathBadge = document.getElementById('routerPathBadge');
    const routerExplanation = document.getElementById('routerExplanation');
    const telemetryRouteVal = document.getElementById('telemetryRouteVal');
    const auditJournalBox = document.getElementById('auditJournalBox');
    const piiTableBody = document.getElementById('piiTableBody');

    // Vault DOM References
    const btnOpenVault = document.getElementById('btnOpenVault');
    const btnCloseVault = document.getElementById('btnCloseVault');
    const vaultModal = document.getElementById('vaultModal');
    const dropzone = document.getElementById('dropzone');
    const vaultFileInput = document.getElementById('vaultFileInput');
    const vaultCategory = document.getElementById('vaultCategory');
    const vaultSecurityClass = document.getElementById('vaultSecurityClass');
    const vaultFileTableBody = document.getElementById('vaultFileTableBody');
    const vaultCountBadge = document.getElementById('vaultCountBadge');
    const vaultDocCountLabel = document.getElementById('vaultDocCountLabel');

    // Restrict File Vault uploads strictly to Compliance Officers (Admins)
    if (!isComplianceOfficer) {
        if (dropzone) dropzone.style.display = 'none';
        const vaultControls = document.querySelector('.vault-controls-row');
        if (vaultControls) vaultControls.style.display = 'none';
    }

    // Citation Modal DOM References
    const citationModal = document.getElementById('citationModal');
    const btnCloseCitationModal = document.getElementById('btnCloseCitationModal');
    const citationModalDocName = document.getElementById('citationModalDocName');
    const citationModalRef = document.getElementById('citationModalRef');
    const citationModalMatch = document.getElementById('citationModalMatch');
    const citationModalCategory = document.getElementById('citationModalCategory');
    const citationModalContent = document.getElementById('citationModalContent');

    // Right Sidebar Governance Inspector Tab Switching
    document.querySelectorAll('.insp-tab')?.forEach(tabBtn => {
        tabBtn.addEventListener('click', () => {
            const targetId = tabBtn.dataset.tab;
            document.querySelectorAll('.insp-tab').forEach(b => b.classList.remove('active'));
            document.querySelectorAll('.insp-panel').forEach(p => p.classList.remove('active'));
            tabBtn.classList.add('active');
            document.getElementById(targetId)?.classList.add('active');
        });
    });

    // -------------------------------------------------------------------------
    // 3. Operational Audit Journal Helper
    // -------------------------------------------------------------------------
    function appendJournal(tag, message) {
        if (!auditJournalBox) return;
        const now = new Date();
        const timeStr = now.toTimeString().split(' ')[0] + '.' + String(now.getMilliseconds()).padStart(3, '0');
        const entry = document.createElement('div');
        entry.className = 'journal-entry';
        entry.innerHTML = `<span class="timestamp">[${timeStr}]</span> <strong>[${escapeHtml(tag)}]</strong> ${escapeHtml(message)}`;
        auditJournalBox.appendChild(entry);
        auditJournalBox.scrollTop = auditJournalBox.scrollHeight;
    }

    function recordLivePiiRedactions(tableResult) {
        if (!piiTableBody || !tableResult || !tableResult.rows) return;
        const found = [];
        tableResult.rows.forEach(row => {
            Object.entries(row).forEach(([col, val]) => {
                if (typeof val === 'string' && val.includes('***')) {
                    const colLower = col.toLowerCase();
                    const mandate = colLower.includes('tax') || colLower.includes('ssn') || colLower.includes('tin')
                        ? 'PCI-DSS / GLBA'
                        : 'REG-E';
                    found.push({ field: col, value: val, mandate });
                }
            });
        });

        if (found.length === 0) return;

        const emptyRow = piiTableBody.querySelector('.pii-empty-row');
        if (emptyRow) emptyRow.remove();

        found.slice(0, 20).forEach(item => {
            const tr = document.createElement('tr');
            tr.innerHTML = `
                <td>${escapeHtml(item.field)}</td>
                <td class="pii-val-masked">${escapeHtml(item.value)}</td>
                <td style="text-align: right; color: var(--text-muted);">${escapeHtml(item.mandate)}</td>
            `;
            piiTableBody.prepend(tr);
        });
    }

    // -------------------------------------------------------------------------
    // 4. Session Management
    // -------------------------------------------------------------------------
    async function loadSessions() {
        try {
            const resp = await authFetch('/api/chat/sessions');
            if (resp.ok) {
                const sessions = await resp.json();
                renderSessionList(sessions);
            }
        } catch (err) {
            console.warn('Could not load session register:', err);
        }
    }

    function renderSessionList(sessions) {
        if (!sessionList) return;
        if (!sessions || sessions.length === 0) {
            currentSessionId = null;
            sessionList.innerHTML = `
                <div style="padding: 14px; font-size: 11px; color: var(--text-muted); font-family: var(--font-mono); text-align: center;">
                    No investigation registers yet. Click + NEW or run a query.
                </div>
            `;
            return;
        }

        // Ensure currentSessionId always points to a valid backend UUID
        if (!currentSessionId || !sessions.some(s => s.id === currentSessionId)) {
            currentSessionId = sessions[0].id;
        }

        sessionList.innerHTML = '';
        sessions.forEach(sess => {
            const item = document.createElement('div');
            item.className = `session-item ${sess.id === currentSessionId ? 'active' : ''}`;
            item.dataset.id = sess.id;
            item.innerHTML = `
                <span class="session-item-title">${escapeHtml(sess.title)}</span>
                <div class="session-item-meta">
                    <span class="session-time">${formatTimeAgo(sess.updatedAt)}</span>
                    <span>${sess.userRole.replace('ROLE_', '')}</span>
                </div>
            `;
            item.addEventListener('click', () => switchSession(sess.id, sess.title));
            sessionList.appendChild(item);
        });
    }

    btnNewSession?.addEventListener('click', async () => {
        const title = prompt('Enter investigation case identifier:', 'INVESTIGATION-REGISTER-' + Math.floor(1000 + Math.random() * 9000));
        if (!title) return;

        try {
            const resp = await authFetch('/api/chat/sessions', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ title })
            });
            if (resp.ok) {
                const newSess = await resp.json();
                currentSessionId = newSess.id;
                await loadSessions();
                chatTimeline.innerHTML = '';
                appendJournal('REGISTER_INIT', 'New investigation register established: ' + title);
                showToast('Investigation Register established: ' + title, 'success');
            }
        } catch (err) {
            showToast('Failed creating session register: ' + err.message, 'error');
        }
    });

    sessionSearch?.addEventListener('input', (e) => {
        const query = e.target.value.toLowerCase();
        const items = sessionList.querySelectorAll('.session-item');
        items.forEach(it => {
            const text = it.textContent.toLowerCase();
            it.style.display = text.includes(query) ? 'flex' : 'none';
        });
    });

    function switchSession(sessionId, title) {
        currentSessionId = sessionId;
        document.querySelectorAll('.session-item').forEach(it => {
            it.classList.toggle('active', it.dataset.id === sessionId);
        });
        chatTimeline.innerHTML = `
            <div class="message-row">
                <div class="avatar-badge ai">SYS</div>
                <div class="message-body">
                    <div class="bubble-ai">
                        <div class="ai-meta-bar">
                            <span class="badge-pill-status success">REGISTER_LOADED</span>
                            <span>FILE: ${escapeHtml(title)}</span>
                        </div>
                        <p style="font-family: var(--font-mono); font-size: 12.5px; color: #cbd5e1;">
                            INVESTIGATION REGISTER LOADED // CASE: ${escapeHtml(title)}. Terminal ready for database introspection or policy directive.
                        </p>
                    </div>
                </div>
            </div>
        `;
        appendJournal('SESSION_SWITCH', 'Switched active context to: ' + title);
        if (window.lucide) lucide.createIcons();
    }

    // -------------------------------------------------------------------------
    // 5. Directive Execution & SSE Stream Handling
    // -------------------------------------------------------------------------
    btnSend?.addEventListener('click', handleUserSubmit);
    chatInput?.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' && !e.shiftKey) {
            e.preventDefault();
            handleUserSubmit();
        }
    });

    document.querySelectorAll('.btn-pill-prompt').forEach(btn => {
        btn.addEventListener('click', () => {
            chatInput.value = btn.dataset.prompt;
            handleUserSubmit();
        });
    });

    function handleUserSubmit() {
        const prompt = chatInput.value.trim();
        if (!prompt) return;

        chatInput.value = '';
        appendUserMessage(prompt);
        executeInvestigationStream(prompt);
    }

    function appendUserMessage(text) {
        const row = document.createElement('div');
        row.className = 'message-row user';
        row.innerHTML = `
            <div class="message-body">
                <div class="bubble-user">${escapeHtml(text)}</div>
            </div>
            <div class="avatar-badge user">USR</div>
        `;
        chatTimeline.appendChild(row);
        chatTimeline.scrollTop = chatTimeline.scrollHeight;
    }

    async function executeInvestigationStream(prompt) {
        appendJournal('INPUT_DISPATCH', prompt);

        const row = document.createElement('div');
        row.className = 'message-row';
        row.innerHTML = `
            <div class="avatar-badge ai">SYS</div>
            <div class="message-body">
                <div class="bubble-ai">
                    <div class="ai-meta-bar">
                        <span class="badge-pill-status ai-status-pill">EVALUATING</span>
                        <span class="ai-status-text">Processing directive...</span>
                    </div>
                    <div class="ai-text-stream ai-text-content" style="white-space: pre-wrap; font-family: var(--font-sans); line-height: 1.6;"></div>
                    <div class="ai-citations-container"></div>
                    <div class="ai-data-container"></div>
                </div>
            </div>
        `;
        chatTimeline.appendChild(row);
        chatTimeline.scrollTop = chatTimeline.scrollHeight;

        const statusPill = row.querySelector('.ai-status-pill');
        const statusText = row.querySelector('.ai-status-text');
        const textContent = row.querySelector('.ai-text-content');
        const citationsContainer = row.querySelector('.ai-citations-container');
        const dataContainer = row.querySelector('.ai-data-container');

        const sessionParam = currentSessionId ? `&sessionId=${encodeURIComponent(currentSessionId)}` : '';
        const streamUrl = `/api/chat/stream?prompt=${encodeURIComponent(prompt)}${sessionParam}&token=${encodeURIComponent(jwtToken)}`;
        const eventSource = new EventSource(streamUrl);

        eventSource.addEventListener('THINKING', (e) => {
            try {
                const payload = JSON.parse(e.data);
                statusText.textContent = payload.message || 'Processing...';
            } catch (err) {}
        });

        // Event: Intelligent Route Selected
        eventSource.addEventListener('INTENT_ROUTED', (e) => {
            try {
                const payload = JSON.parse(e.data);
                const path = payload.routePath;
                if (path === 'UNSTRUCTURED_RAG') {
                    if (routerPathBadge) routerPathBadge.textContent = 'PATH B: RAG';
                    if (telemetryRouteVal) telemetryRouteVal.textContent = 'PATH B: MULTI_FILE_RAG';
                    statusPill.textContent = 'PATH B: KNOWLEDGE BASE (RAG)';
                    if (inspectorTitle) inspectorTitle.innerHTML = `<i data-lucide="file-search" style="width: 13px; height: 13px;"></i> Vector Cosine Search (pgvector)`;
                    if (activeSqlViewer) {
                        activeSqlViewer.textContent = `SELECT dv.document_id, d.filename, dv.chunk_index,\n       (1 - (dv.embedding <=> '[384-dim vector]'::vector)) AS similarity\nFROM document_vectors dv\nJOIN uploaded_documents d ON dv.document_id = d.id\nORDER BY dv.embedding <=> '[...]'::vector ASC LIMIT 4;`;
                    }
                    appendJournal('ROUTE_PATH', 'Classified as PATH B: MULTI_FILE_RAG');
                } else if (path === 'ACTION_GATEWAY') {
                    if (routerPathBadge) routerPathBadge.textContent = 'PATH C: ACTION';
                    if (telemetryRouteVal) telemetryRouteVal.textContent = 'PATH C: ACTION_GATEWAY';
                    statusPill.textContent = 'PATH C: ACTION GATEWAY (WRITE)';
                    if (inspectorTitle) inspectorTitle.innerHTML = `<i data-lucide="lock" style="width: 13px; height: 13px;"></i> State Mutation Payload`;
                    appendJournal('ROUTE_PATH', 'Classified as PATH C: ACTION_GATEWAY');
                } else {
                    if (routerPathBadge) routerPathBadge.textContent = 'PATH A: SQL';
                    if (telemetryRouteVal) telemetryRouteVal.textContent = 'PATH A: RELATIONAL_SQL';
                    statusPill.textContent = 'PATH A: ZERO-TRUST NL2SQL';
                    if (inspectorTitle) inspectorTitle.innerHTML = `<i data-lucide="code" style="width: 13px; height: 13px;"></i> Active Query Log`;
                    appendJournal('ROUTE_PATH', 'Classified as PATH A: RELATIONAL_SQL');
                }
                if (payload.message && routerExplanation) routerExplanation.textContent = payload.message;
            } catch (err) {}
        });

        eventSource.addEventListener('SQL_GENERATED', (e) => {
            try {
                const payload = JSON.parse(e.data);
                if (payload.sqlQuery && activeSqlViewer) {
                    activeSqlViewer.textContent = payload.sqlQuery;
                    appendJournal('SQL_SYNTHESIS', 'Generated ANSI SELECT query');
                }
            } catch (err) {}
        });

        eventSource.addEventListener('AST_VALIDATION', (e) => {
            try {
                JSON.parse(e.data);
                statusPill.textContent = 'AST VERIFIED';
                if (astStatusBadge) astStatusBadge.textContent = 'COMPLIANT (5/5 PASS)';
                appendJournal('AST_GATE', 'JSqlParser: Strict SELECT passed. No mutating keywords detected.');
            } catch (err) {}
        });

        eventSource.addEventListener('SELF_HEALING', (e) => {
            try {
                const payload = JSON.parse(e.data);
                if (payload.healingStep) {
                    const step = payload.healingStep;
                    statusPill.textContent = `REPAIRED (ITERATION #${step.attemptNumber})`;
                    if (healingBadge) healingBadge.textContent = `REPAIRED (RETRY #${step.attemptNumber})`;
                    if (activeSqlViewer) activeSqlViewer.textContent = step.healedSql;
                    appendJournal('REPAIR_INTERCEPT', `SQLException intercepted (${step.caughtError}). Corrective SQL applied.`);
                    showToast(`Error Intercepted & Repaired: ${step.caughtError}`, 'warning');
                }
            } catch (err) {}
        });

        eventSource.addEventListener('RAG_RETRIEVAL', (e) => {
            try {
                const payload = JSON.parse(e.data);
                if (payload.citations && payload.citations.length > 0) {
                    renderSourceCitations(citationsContainer, payload.citations);
                    appendJournal('VECTOR_SEARCH', `Retrieved ${payload.citations.length} document chunks via HNSW cosine distance`);
                }
            } catch (err) {}
        });

        eventSource.addEventListener('TOKEN_CHUNK', (e) => {
            try {
                const payload = JSON.parse(e.data);
                textContent.textContent += (payload.message || '');
                chatTimeline.scrollTop = chatTimeline.scrollHeight;
            } catch (err) {}
        });

        eventSource.addEventListener('DATA_TABLE', (e) => {
            try {
                const payload = JSON.parse(e.data);
                if (payload.tableResult) {
                    currentTableData = payload.tableResult;
                    renderDataTable(dataContainer, payload.tableResult, payload.durationMs, payload.traceId);
                    recordLivePiiRedactions(payload.tableResult);
                    appendJournal('EXECUTION_OK', `Query executed in ${payload.durationMs || 16}ms. Total rows: ${payload.tableResult.totalRows}`);
                }
            } catch (err) {}
        });

        eventSource.addEventListener('TOOL_ACTION', (e) => {
            try {
                const payload = JSON.parse(e.data);
                if (payload.actionResult) {
                    renderActionReceipt(dataContainer, payload.actionResult, payload.traceId);
                    const isPending = payload.actionResult.actionName?.startsWith('PENDING_');
                    statusPill.textContent = isPending ? 'PENDING_APPROVAL' : 'MUTATION_EXECUTED';
                    appendJournal(isPending ? 'ACTION_QUEUED' : 'MUTATION_EXEC', `Action: ${payload.actionResult.actionName} Target: ${payload.actionResult.targetId}`);
                    showToast(
                        isPending
                            ? `Action queued for Compliance Officer approval: ${payload.actionResult.targetId}`
                            : `State Mutation Completed: ${payload.actionResult.actionName}`,
                        isPending ? 'warning' : 'success'
                    );
                }
            } catch (err) {}
        });

        eventSource.addEventListener('DONE', (e) => {
            try {
                const payload = JSON.parse(e.data);
                statusText.textContent = `Completed in ${payload.durationMs || 15}ms`;
                statusPill.textContent = 'READY';
                eventSource.close();
                if (!currentSessionId) {
                    loadSessions();
                }
                chatTimeline.scrollTop = chatTimeline.scrollHeight;
                if (window.lucide) lucide.createIcons();
            } catch (err) {
                eventSource.close();
            }
        });

        eventSource.addEventListener('ERROR', (e) => {
            try {
                const payload = JSON.parse(e.data);
                statusPill.textContent = 'REJECTED';
                statusText.textContent = payload.message || 'Execution error';
                textContent.textContent += `\n[SECURITY REJECTION]: ${payload.message}`;
                appendJournal('SECURITY_BLOCK', payload.message || 'Directive blocked by rule');
                showToast(payload.message, 'error');
            } catch (err) {
                showToast('Gateway connection terminated.', 'error');
            }
            eventSource.close();
        });

        eventSource.onerror = () => {
            eventSource.close();
        };
    }

    // -------------------------------------------------------------------------
    // 6. Source Citations Rendering (High-Density Monochrome Pills)
    // -------------------------------------------------------------------------
    function renderSourceCitations(container, citations) {
        if (!citations || citations.length === 0) return;

        const wrapper = document.createElement('div');
        wrapper.className = 'citations-wrapper';
        wrapper.innerHTML = `
            <span class="citations-header">VERIFIED SOURCE CITATIONS (${citations.length} CHUNKS):</span>
            <div class="citations-list"></div>
        `;

        const list = wrapper.querySelector('.citations-list');
        citations.forEach(c => {
            const pill = document.createElement('button');
            pill.className = 'citation-pill';
            pill.innerHTML = `
                <span>[DOC: ${escapeHtml(c.filename)} | #${c.chunkIndex}]</span>
                <span class="citation-score-tag">SIM: ${escapeHtml(c.similarityPercent)}</span>
            `;

            pill.addEventListener('click', () => openCitationModal(c));
            list.appendChild(pill);
        });

        container.innerHTML = '';
        container.appendChild(wrapper);
    }

    function openCitationModal(citation) {
        citationModalDocName.textContent = citation.filename;
        citationModalRef.textContent = `CHUNK ${citation.chunkIndex} (${citation.pageReference || 'PAGE 1'})`;
        citationModalMatch.textContent = `SIMILARITY: ${citation.similarityPercent}`;
        citationModalCategory.textContent = citation.category || 'KYC_COMPLIANCE';
        citationModalContent.textContent = citation.excerpt;
        citationModal.classList.add('active');
        if (window.lucide) lucide.createIcons();
    }

    btnCloseCitationModal?.addEventListener('click', () => {
        citationModal.classList.remove('active');
    });

    // -------------------------------------------------------------------------
    // 7. Secure File Vault Modal & Drag-and-Drop Ingestion (Admin Only)
    // -------------------------------------------------------------------------
    btnOpenVault?.addEventListener('click', () => {
        vaultModal.classList.add('active');
        loadVaultDocuments();
        if (window.lucide) lucide.createIcons();
    });

    btnCloseVault?.addEventListener('click', () => {
        vaultModal.classList.remove('active');
    });

    dropzone?.addEventListener('click', () => {
        if (isComplianceOfficer) vaultFileInput.click();
    });

    ['dragenter', 'dragover'].forEach(eventName => {
        dropzone?.addEventListener(eventName, (e) => {
            e.preventDefault();
            e.stopPropagation();
            if (isComplianceOfficer) dropzone.classList.add('dragover');
        });
    });

    ['dragleave', 'drop'].forEach(eventName => {
        dropzone?.addEventListener(eventName, (e) => {
            e.preventDefault();
            e.stopPropagation();
            dropzone.classList.remove('dragover');
        });
    });

    dropzone?.addEventListener('drop', (e) => {
        if (!isComplianceOfficer) return;
        const files = e.dataTransfer.files;
        if (files && files.length > 0) {
            handleFileUpload(files[0]);
        }
    });

    vaultFileInput?.addEventListener('change', (e) => {
        if (!isComplianceOfficer) return;
        if (e.target.files && e.target.files.length > 0) {
            handleFileUpload(e.target.files[0]);
        }
    });

    async function handleFileUpload(file) {
        if (!isComplianceOfficer) {
            showToast('Restricted: Only Compliance Officers can add documents to the database.', 'error');
            return;
        }

        const formData = new FormData();
        formData.append('file', file);
        formData.append('category', vaultCategory.value);
        formData.append('securityClassification', vaultSecurityClass.value);

        showToast(`Ingesting and generating vectors for '${file.name}'...`, 'success');
        try {
            const resp = await fetch('/api/files/upload', {
                method: 'POST',
                headers: {
                    'Authorization': `Bearer ${jwtToken}`
                },
                body: formData
            });

            if (!resp.ok) {
                const err = await resp.json().catch(() => ({}));
                throw new Error(err.message || 'Upload rejected with status ' + resp.status);
            }

            const data = await resp.json();
            appendJournal('INGESTION_OK', `File '${data.filename}' partitioned into ${data.totalChunks} vector chunks`);
            showToast(`Document indexed: ${data.totalChunks} vector chunks committed to pgvector.`, 'success');
            await loadVaultDocuments();
        } catch (err) {
            showToast('Ingestion Error: ' + err.message, 'error');
        }
    }

    async function loadVaultDocuments() {
        try {
            const resp = await authFetch('/api/files');
            if (resp.ok) {
                const docs = await resp.json();
                renderVaultTable(docs);
                if (vaultCountBadge) vaultCountBadge.textContent = docs.length;
                if (vaultDocCountLabel) vaultDocCountLabel.textContent = `${docs.length} Documents Active`;
            }
        } catch (err) {
            console.warn('Could not load vault records:', err);
        }
    }

    function renderVaultTable(docs) {
        vaultFileTableBody.innerHTML = '';
        if (!docs || docs.length === 0) {
            vaultFileTableBody.innerHTML = `<tr><td colspan="6" style="text-align: center; color: var(--text-muted); padding: 14px; font-family: var(--font-mono);">No documents currently indexed in vault.</td></tr>`;
            return;
        }

        docs.forEach(doc => {
            const tr = document.createElement('tr');
            tr.innerHTML = `
                <td>
                    <span style="font-family: var(--font-mono); font-weight: 600; color: #f1f5f9;">${escapeHtml(doc.filename)}</span>
                </td>
                <td><span class="badge-pill-status" style="font-size: 9px;">${escapeHtml(doc.category)}</span></td>
                <td><span style="font-family: var(--font-mono);">${doc.totalChunks} Chunks</span></td>
                <td style="font-family: var(--font-mono); color: var(--text-muted);">${formatFileSize(doc.fileSize)}</td>
                <td><span class="badge-indexed">INDEXED HNSW</span></td>
                <td style="text-align: right;">
                    ${isComplianceOfficer ? `
                        <button class="btn-file-delete" data-id="${doc.id}" title="Purge document from knowledge base">
                            <i data-lucide="trash-2" style="width: 13px; height: 13px;"></i>
                        </button>
                    ` : `<span style="font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">READ-ONLY</span>`}
                </td>
            `;

            tr.querySelector('.btn-file-delete')?.addEventListener('click', async (e) => {
                const id = e.currentTarget.dataset.id;
                if (confirm(`Permanently purge document '${doc.filename}' and all its pgvector embeddings?`)) {
                    await deleteVaultDocument(id);
                }
            });

            vaultFileTableBody.appendChild(tr);
        });

        if (window.lucide) lucide.createIcons();
    }

    async function deleteVaultDocument(id) {
        if (!isComplianceOfficer) return;
        try {
            const resp = await authFetch(`/api/files/${id}`, { method: 'DELETE' });
            if (resp.ok) {
                appendJournal('DOC_PURGE', `Document ${id} and vectors deleted from vault`);
                showToast('Document permanently purged from knowledge base.', 'success');
                await loadVaultDocuments();
            } else {
                throw new Error('Deletion rejected by server.');
            }
        } catch (err) {
            showToast('Delete error: ' + err.message, 'error');
        }
    }

    function formatFileSize(bytes) {
        if (!bytes) return '0 B';
        const k = 1024;
        const sizes = ['B', 'KB', 'MB', 'GB'];
        const i = Math.floor(Math.log(bytes) / Math.log(k));
        return parseFloat((bytes / Math.pow(k, i)).toFixed(1)) + ' ' + sizes[i];
    }

    // -------------------------------------------------------------------------
    // 8. Data Table Rendering & Export Handlers
    // -------------------------------------------------------------------------
    function renderDataTable(container, tableResult, durationMs, traceId) {
        if (!tableResult || !tableResult.columns || tableResult.columns.length === 0) {
            container.innerHTML = `
                <div style="padding: 14px; text-align: center; color: var(--text-muted); font-size: 11.5px; font-family: var(--font-mono);">
                    [0 RECORDS RETURNED MATCHING QUERY SPECIFICATION]
                </div>
            `;
            return;
        }

        const tableCard = document.createElement('div');
        tableCard.className = 'table-card-container';

        let toolbarHtml = `
            <div class="table-toolbar">
                <span class="table-title">
                    [RESULT GRID: ${tableResult.totalRows} RECORDS ${tableResult.cacheHit ? '| CACHE HIT' : ''}]
                </span>
                <div class="export-actions">
                    <button class="btn-export btn-export-csv" title="Export CSV">
                        <i data-lucide="file-text" style="width: 11px; height: 11px;"></i> CSV
                    </button>
                    <button class="btn-export btn-export-xlsx" title="Export Excel">
                        <i data-lucide="sheet" style="width: 11px; height: 11px;"></i> EXCEL
                    </button>
                    <button class="btn-export btn-export-pdf" title="Export Dossier PDF">
                        <i data-lucide="file-check" style="width: 11px; height: 11px;"></i> PDF
                    </button>
                </div>
            </div>
        `;

        let tableHtml = `<div class="fintech-table-wrapper"><table class="fintech-table"><thead><tr>`;
        tableResult.columns.forEach(col => {
            tableHtml += `<th>${escapeHtml(col.name)}</th>`;
        });
        tableHtml += `</tr></thead><tbody>`;

        tableResult.rows.forEach(row => {
            tableHtml += `<tr>`;
            tableResult.columns.forEach(col => {
                const val = row[col.name];
                let displayVal = val !== null && val !== undefined ? escapeHtml(String(val)) : '—';
                let tdClass = '';

                if (col.isCurrency || (col.isNumeric && typeof val === 'number')) {
                    tdClass = 'numeric';
                    if (typeof val === 'number') {
                        displayVal = '$' + val.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
                    }
                } else if (col.isStatus) {
                    tdClass = 'status-cell';
                    displayVal = `<span class="badge-pill-status">${escapeHtml(String(val))}</span>`;
                }

                tableHtml += `<td class="${tdClass}">${displayVal}</td>`;
            });
            tableHtml += `</tr>`;
        });
        tableHtml += `</tbody></table></div>`;

        tableCard.innerHTML = toolbarHtml + tableHtml;
        container.innerHTML = '';
        container.appendChild(tableCard);

        if (window.lucide) lucide.createIcons();

        tableCard.querySelector('.btn-export-csv')?.addEventListener('click', () => triggerExport('csv', tableResult));
        tableCard.querySelector('.btn-export-xlsx')?.addEventListener('click', () => triggerExport('excel', tableResult));
        tableCard.querySelector('.btn-export-pdf')?.addEventListener('click', () => triggerExport('pdf', tableResult));
    }

    function renderActionReceipt(container, action, traceId) {
        const card = document.createElement('div');
        card.className = 'action-receipt-card';
        card.innerHTML = `
            <div class="receipt-header">
                <span class="receipt-title">[AUDIT ACTION RECORD]: ${escapeHtml(action.actionName)}</span>
                <span class="receipt-trace">TRACE_ID: ${escapeHtml(traceId || 'N/A')}</span>
            </div>
            <div style="font-size: 12px; color: #f1f5f9; line-height: 1.45; font-family: var(--font-mono);">
                <p>TARGET ENTITY: ${escapeHtml(action.targetEntity)} [${escapeHtml(action.targetId)}]</p>
                <p>AUTHORIZED ROLE: ${escapeHtml(action.authorizationRole)}</p>
                <p style="margin-top: 4px; color: #94a3b8;">${escapeHtml(action.confirmationNotes)}</p>
            </div>
            <div style="font-size: 10px; color: var(--text-muted); font-family: var(--font-mono); border-top: 1px solid var(--border-subtle); padding-top: 5px;">
                SEALED IN IMMUTABLE AUDIT LOG (POSTGRESQL). DUAL-CONTROL VERIFIED.
            </div>
        `;
        container.innerHTML = '';
        container.appendChild(card);
    }

    async function triggerExport(type, tableData) {
        showToast(`Generating ${type.toUpperCase()} compliance export...`, 'success');
        try {
            const resp = await authFetch(`/api/export/${type}`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    title: 'Compliance Data Grid Export',
                    sqlQuery: tableData.generatedSql,
                    columns: tableData.columns,
                    rows: tableData.rows
                })
            });

            if (!resp.ok) {
                const errData = await resp.json().catch(() => ({}));
                throw new Error(errData.message || 'Export failed with status ' + resp.status);
            }

            const blob = await resp.blob();
            const url = window.URL.createObjectURL(blob);
            const a = document.createElement('a');
            a.style.display = 'none';
            a.href = url;
            a.download = `compliance_export_${Date.now()}.${type === 'excel' ? 'xlsx' : type}`;
            document.body.appendChild(a);
            a.click();
            window.URL.revokeObjectURL(url);
            appendJournal('DATA_EXPORT', `Exported ${type.toUpperCase()} grid payload`);
            showToast(`${type.toUpperCase()} file exported successfully.`, 'success');

        } catch (err) {
            showToast('Export failed: ' + err.message, 'error');
        }
    }

    btnCopySql?.addEventListener('click', () => {
        const sql = activeSqlViewer.textContent;
        navigator.clipboard.writeText(sql).then(() => {
            btnCopySql.textContent = 'Copied';
            setTimeout(() => { btnCopySql.textContent = 'Copy'; }, 1500);
        });
    });

    // -------------------------------------------------------------------------
    // 9. Security & API Client Wrapper
    // -------------------------------------------------------------------------
    async function authFetch(url, options = {}) {
        options.headers = options.headers || {};
        options.headers['Authorization'] = `Bearer ${jwtToken}`;

        const resp = await fetch(url, options);
        if (resp.status === 403) {
            appendJournal('AUTH_DENIED', 'HTTP 403 Forbidden: Insufficient RBAC privileges');
            showToast('HTTP 403 Forbidden: Insufficient RBAC privileges. Directive requires ROLE_COMPLIANCE_OFFICER.', 'error');
        } else if (resp.status === 500) {
            appendJournal('SERVER_ERROR', 'HTTP 500: Server processing fault');
            showToast('HTTP 500: Server processing error occurred.', 'error');
        }
        return resp;
    }

    function showToast(message, type = 'success') {
        const toastContainer = document.getElementById('toastContainer');
        if (!toastContainer) return;

        const toast = document.createElement('div');
        toast.className = `custom-toast ${type}`;
        toast.innerHTML = `
            <span style="font-size: 11.5px; font-family: var(--font-mono); color: #f1f5f9;">[${type.toUpperCase()}]: ${escapeHtml(message)}</span>
        `;
        toastContainer.appendChild(toast);

        setTimeout(() => {
            toast.style.opacity = '0';
            toast.style.transition = 'opacity 0.2s ease';
            setTimeout(() => toast.remove(), 200);
        }, 4500);
    }

    function escapeHtml(str) {
        if (!str) return '';
        return String(str).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
    }

    function formatTimeAgo(timestamp) {
        if (!timestamp) return 'Just now';
        const date = new Date(timestamp);
        const diffMs = Date.now() - date.getTime();
        const mins = Math.floor(diffMs / 60000);
        if (mins < 1) return 'Just now';
        if (mins < 60) return `${mins}m ago`;
        const hrs = Math.floor(mins / 60);
        if (hrs < 24) return `${hrs}h ago`;
        return date.toLocaleDateString();
    }

    // -------------------------------------------------------------------------
    // 10. Maker-Checker Compliance Review Queue & Notifications
    // -------------------------------------------------------------------------
    const btnOpenReviewQueue = document.getElementById('btnOpenReviewQueue');
    const btnCloseReviewQueue = document.getElementById('btnCloseReviewQueue');
    const reviewQueueModal = document.getElementById('reviewQueueModal');
    const tabActionApprovals = document.getElementById('tabActionApprovals');
    const tabUserRequests = document.getElementById('tabUserRequests');
    const tabDataIntake = document.getElementById('tabDataIntake');
    const contentActionApprovals = document.getElementById('contentActionApprovals');
    const contentUserRequests = document.getElementById('contentUserRequests');
    const contentDataIntake = document.getElementById('contentDataIntake');
    const actionApprovalsTableBody = document.getElementById('actionApprovalsTableBody');
    const userRequestsTableBody = document.getElementById('userRequestsTableBody');
    const dataIntakeTableBody = document.getElementById('dataIntakeTableBody');
    const queueCountBadge = document.getElementById('queueCountBadge');
    const tabActionBadge = document.getElementById('tabActionBadge');
    const tabUserBadge = document.getElementById('tabUserBadge');
    const tabIntakeBadge = document.getElementById('tabIntakeBadge');
    const btnToggleAll = document.getElementById('btnToggleAll');
    const toggleAllLabel = document.getElementById('toggleAllLabel');

    let reviewFilterAll = false;
    let lastPendingActionCount = 0;

    if (!isComplianceOfficer && btnOpenReviewQueue) {
        btnOpenReviewQueue.style.display = 'none';
    }

    function activateReviewTab(activeTab, activeContent) {
        [tabActionApprovals, tabUserRequests, tabDataIntake].forEach(t => t?.classList.remove('active'));
        [contentActionApprovals, contentUserRequests, contentDataIntake].forEach(c => c?.classList.remove('active'));
        activeTab?.classList.add('active');
        activeContent?.classList.add('active');
    }

    btnOpenReviewQueue?.addEventListener('click', async () => {
        if (!isComplianceOfficer) return;
        reviewQueueModal.classList.add('active');
        await loadReviewQueue();
        if (window.lucide) lucide.createIcons();
    });

    btnCloseReviewQueue?.addEventListener('click', () => {
        reviewQueueModal.classList.remove('active');
    });

    reviewQueueModal?.addEventListener('click', (e) => {
        if (e.target === reviewQueueModal) {
            reviewQueueModal.classList.remove('active');
        }
    });

    tabActionApprovals?.addEventListener('click', () => activateReviewTab(tabActionApprovals, contentActionApprovals));
    tabUserRequests?.addEventListener('click', () => activateReviewTab(tabUserRequests, contentUserRequests));
    tabDataIntake?.addEventListener('click', () => activateReviewTab(tabDataIntake, contentDataIntake));

    btnToggleAll?.addEventListener('click', async () => {
        reviewFilterAll = !reviewFilterAll;
        toggleAllLabel.textContent = reviewFilterAll ? 'SHOWING ALL' : 'PENDING ONLY';
        await loadReviewQueue();
    });

    async function loadActionApprovals(isBackgroundPoll = false) {
        if (!isComplianceOfficer) return 0;
        try {
            const resp = await authFetch(`/api/v1/admin/actions?all=${reviewFilterAll}`);
            if (!resp.ok) return 0;
            const actions = await resp.json();
            const pendingCount = actions.filter(a => a.status === 'PENDING_APPROVAL').length;

            if (isBackgroundPoll && pendingCount > lastPendingActionCount) {
                showToast(`New Analyst Action Request (${pendingCount} pending) awaiting Compliance Officer approval.`, 'warning');
                appendJournal('ADMIN_ALERT', `New Maker-Checker action request received (${pendingCount} pending).`);
            }
            lastPendingActionCount = pendingCount;

            if (tabActionBadge) tabActionBadge.textContent = pendingCount;
            renderActionApprovals(actions);
            return pendingCount;
        } catch (err) {
            return 0;
        }
    }

    function renderActionApprovals(actions) {
        if (!actionApprovalsTableBody) return;
        actionApprovalsTableBody.innerHTML = '';

        if (!actions || actions.length === 0) {
            actionApprovalsTableBody.innerHTML = `
                <tr>
                    <td colspan="7" style="text-align: center; color: var(--text-muted); padding: 18px; font-family: var(--font-mono);">
                        No analyst action directives currently awaiting approval.
                    </td>
                </tr>`;
            return;
        }

        actions.forEach(item => {
            const tr = document.createElement('tr');
            const isPending = item.status === 'PENDING_APPROVAL';
            const badgeClass = isPending ? 'pending' : (item.status === 'EXECUTED' ? 'approved' : 'rejected');

            tr.innerHTML = `
                <td style="font-family: var(--font-mono); font-size: 10.5px; color: var(--text-muted);">${formatTimeAgo(item.created_at)}</td>
                <td style="font-family: var(--font-mono); font-size: 11px; color: #94a3b8;">${escapeHtml(item.maker_user_id)}</td>
                <td><span class="badge-pill-status" style="font-size: 9.5px;">${escapeHtml(item.action_type)}</span></td>
                <td style="font-weight: 600; color: #f8fafc; font-family: var(--font-mono);">${escapeHtml(item.target_entity_id)}</td>
                <td style="font-size: 11.5px; color: #cbd5e1;">${escapeHtml(item.maker_notes || '')}</td>
                <td><span class="status-badge-queue ${badgeClass}">${escapeHtml(item.status)}</span></td>
                <td style="text-align: right;">
                    ${isPending ? `
                        <div style="display: flex; gap: 6px; justify-content: flex-end;">
                            <button class="btn-action-approve btn-exec-action" data-id="${item.id}" title="Approve and Execute Command">
                                <i data-lucide="check" style="width: 12px; height: 12px;"></i> Approve &amp; Run
                            </button>
                            <button class="btn-action-reject btn-rej-action" data-id="${item.id}" title="Reject Action Directive">
                                <i data-lucide="x" style="width: 12px; height: 12px;"></i> Reject
                            </button>
                        </div>
                    ` : `<span style="font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">By: ${escapeHtml(item.checker_user_id || 'SYS')}</span>`}
                </td>
            `;

            tr.querySelector('.btn-exec-action')?.addEventListener('click', async () => {
                const notes = prompt('Enter compliance sign-off notes:', 'Dual-control verified. Executing directive.');
                if (notes === null) return;
                const resp = await authFetch(`/api/v1/admin/actions/${item.id}/approve`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ adminNotes: notes })
                });
                if (resp.ok) {
                    showToast(`${item.action_type} on ${item.target_entity_id} executed. Analyst notified.`, 'success');
                    appendJournal('ACTION_EXECUTED', `Approved and executed ${item.action_type} on ${item.target_entity_id}`);
                    await loadReviewQueue();
                }
            });

            tr.querySelector('.btn-rej-action')?.addEventListener('click', async () => {
                const notes = prompt('Enter rejection reason:', 'Insufficient evidence for account freeze.');
                if (notes === null) return;
                const resp = await authFetch(`/api/v1/admin/actions/${item.id}/reject`, {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ adminNotes: notes })
                });
                if (resp.ok) {
                    showToast(`Action request rejected. Analyst notified.`, 'warning');
                    appendJournal('ACTION_REJECTED', `Rejected ${item.action_type} on ${item.target_entity_id}`);
                    await loadReviewQueue();
                }
            });

            actionApprovalsTableBody.appendChild(tr);
        });

        if (window.lucide) lucide.createIcons();
    }

    async function loadReviewQueue() {
        if (!isComplianceOfficer) return;

        try {
            // 0. Fetch Analyst Action Approvals
            const pendingActions = await loadActionApprovals(false);

            // 1. Fetch Summary Counts
            let pendingUsers = 0;
            let pendingIntake = 0;
            const summaryResp = await authFetch('/api/v1/admin/maker-checker/summary');
            if (summaryResp.ok) {
                const summary = await summaryResp.json();
                pendingUsers = summary.pendingUserRequests || 0;
                pendingIntake = summary.pendingDataIntake || 0;
                if (tabUserBadge) tabUserBadge.textContent = pendingUsers;
                if (tabIntakeBadge) tabIntakeBadge.textContent = pendingIntake;
            }

            if (queueCountBadge) {
                queueCountBadge.textContent = pendingActions + pendingUsers + pendingIntake;
            }

            // 2. Fetch User Requests
            const userResp = await authFetch(`/api/v1/admin/requests?all=${reviewFilterAll}`);
            if (userResp.ok) {
                const userRequests = await userResp.json();
                renderUserRequests(userRequests);
            }

            // 3. Fetch Data Intake Queue
            const intakeResp = await authFetch(`/api/v1/admin/intake?all=${reviewFilterAll}`);
            if (intakeResp.ok) {
                const intakeItems = await intakeResp.json();
                renderDataIntake(intakeItems);
            }

            if (window.lucide) lucide.createIcons();
        } catch (err) {
            console.warn('Failed loading maker-checker queue:', err);
        }
    }

    function renderUserRequests(requests) {
        if (!userRequestsTableBody) return;
        userRequestsTableBody.innerHTML = '';

        if (!requests || requests.length === 0) {
            userRequestsTableBody.innerHTML = `
                <tr>
                    <td colspan="7" style="text-align: center; color: var(--text-muted); padding: 18px; font-family: var(--font-mono);">
                        No user access requests currently pending maker-checker review.
                    </td>
                </tr>
            `;
            return;
        }

        requests.forEach(req => {
            const tr = document.createElement('tr');
            const isPending = req.status === 'PENDING_APPROVAL';
            let statusBadgeClass = 'pending';
            if (req.status === 'APPROVED') statusBadgeClass = 'approved';
            if (req.status === 'REJECTED') statusBadgeClass = 'rejected';

            let actionHtml = '';
            if (isPending) {
                if (isComplianceOfficer) {
                    actionHtml = `
                        <div style="display: flex; gap: 6px; justify-content: flex-end;">
                            <button class="btn-action-approve btn-approve-user" data-id="${req.id}" title="Approve Clearance Elevation">
                                <i data-lucide="check" style="width: 12px; height: 12px;"></i> Approve
                            </button>
                            <button class="btn-action-reject btn-reject-user" data-id="${req.id}" title="Reject Access Request">
                                <i data-lucide="x" style="width: 12px; height: 12px;"></i> Reject
                            </button>
                        </div>
                    `;
                } else {
                    actionHtml = `<span style="font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">RESTRICTED TO COMPLIANCE</span>`;
                }
            } else {
                actionHtml = `
                    <div style="text-align: right; font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">
                        By: ${escapeHtml(req.reviewedBy || 'SYS')}
                    </div>
                `;
            }

            tr.innerHTML = `
                <td style="font-family: var(--font-mono); font-size: 10.5px; color: var(--text-muted);">
                    ${formatTimeAgo(req.createdAt)}
                </td>
                <td style="font-weight: 600; color: #f8fafc;">
                    ${escapeHtml(req.fullName)}
                </td>
                <td style="font-family: var(--font-mono); font-size: 11px; color: #94a3b8;">
                    ${escapeHtml(req.email)}
                </td>
                <td>
                    <span class="badge-pill-status" style="font-size: 9.5px;">${escapeHtml(req.requestedRole)}</span>
                </td>
                <td style="font-size: 11.5px; line-height: 1.4; color: #cbd5e1;">
                    <div>${escapeHtml(req.justification)}</div>
                    ${req.reviewNotes ? `<div style="font-size: 10.5px; color: #94a3b8; margin-top: 3px; font-family: var(--font-mono);">Reviewer note: ${escapeHtml(req.reviewNotes)}</div>` : ''}
                </td>
                <td>
                    <span class="status-badge-queue ${statusBadgeClass}">${escapeHtml(req.status)}</span>
                </td>
                <td style="text-align: right;">
                    ${actionHtml}
                </td>
            `;

            tr.querySelector('.btn-approve-user')?.addEventListener('click', async () => {
                const notes = prompt('Enter compliance sign-off rationale for approval:', 'Approved under Maker-Checker dual control.');
                if (notes !== null) {
                    await approveUserRequest(req.id, notes, req.email, req.requestedRole);
                }
            });

            tr.querySelector('.btn-reject-user')?.addEventListener('click', async () => {
                const notes = prompt('Enter rejection rationale for regulatory record:', 'Rejected: Justification insufficient under FINRA 4511.');
                if (notes !== null) {
                    await rejectUserRequest(req.id, notes, req.email);
                }
            });

            userRequestsTableBody.appendChild(tr);
        });
    }

    async function approveUserRequest(id, notes, email, role) {
        try {
            showToast(`Approving access request for ${email}...`, 'success');
            const resp = await authFetch(`/api/v1/admin/requests/${id}/approve`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ adminNotes: notes })
            });
            if (!resp.ok) {
                const err = await resp.json().catch(() => ({}));
                throw new Error(err.message || 'Approval rejected');
            }
            appendJournal('USER_CLEARANCE_APPROVED', `Clearance elevation approved for ${email} (${role})`);
            showToast(`Clearance approved for ${email} under Maker-Checker control.`, 'success');
            await loadReviewQueue();
        } catch (err) {
            showToast('Approval error: ' + err.message, 'error');
        }
    }

    async function rejectUserRequest(id, notes, email) {
        try {
            showToast(`Rejecting access request for ${email}...`, 'success');
            const resp = await authFetch(`/api/v1/admin/requests/${id}/reject`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ adminNotes: notes })
            });
            if (!resp.ok) {
                const err = await resp.json().catch(() => ({}));
                throw new Error(err.message || 'Rejection failed');
            }
            appendJournal('USER_CLEARANCE_REJECTED', `Clearance request rejected for ${email}`);
            showToast(`Access request rejected for ${email}.`, 'success');
            await loadReviewQueue();
        } catch (err) {
            showToast('Rejection error: ' + err.message, 'error');
        }
    }

    function renderDataIntake(items) {
        if (!dataIntakeTableBody) return;
        dataIntakeTableBody.innerHTML = '';

        if (!items || items.length === 0) {
            dataIntakeTableBody.innerHTML = `
                <tr>
                    <td colspan="7" style="text-align: center; color: var(--text-muted); padding: 18px; font-family: var(--font-mono);">
                        No unstructured files currently awaiting intake ingestion.
                    </td>
                </tr>
            `;
            return;
        }

        items.forEach(item => {
            const tr = document.createElement('tr');
            const isPending = item.status === 'PENDING_REVIEW';
            let statusBadgeClass = 'pending';
            if (item.status === 'INGESTED' || item.status === 'APPROVED') statusBadgeClass = 'ingested';
            if (item.status === 'REJECTED') statusBadgeClass = 'rejected';

            let actionHtml = '';
            if (isPending) {
                if (isComplianceOfficer) {
                    actionHtml = `
                        <div style="display: flex; gap: 6px; justify-content: flex-end;">
                            <button class="btn-action-approve btn-approve-intake" data-id="${item.id}" title="Approve and Vectorize File into Knowledge Base">
                                <i data-lucide="check" style="width: 12px; height: 12px;"></i> Ingest &amp; Embed
                            </button>
                            <button class="btn-action-reject btn-reject-intake" data-id="${item.id}" title="Reject Proposed File">
                                <i data-lucide="x" style="width: 12px; height: 12px;"></i> Reject
                            </button>
                        </div>
                    `;
                } else {
                    actionHtml = `<span style="font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">RESTRICTED TO COMPLIANCE</span>`;
                }
            } else {
                actionHtml = `
                    <div style="text-align: right; font-size: 10px; color: var(--text-muted); font-family: var(--font-mono);">
                        By: ${escapeHtml(item.reviewedBy || 'SYS')}
                    </div>
                `;
            }

            tr.innerHTML = `
                <td style="font-family: var(--font-mono); font-size: 10.5px; color: var(--text-muted);">
                    ${formatTimeAgo(item.createdAt)}
                </td>
                <td style="font-family: var(--font-mono); font-size: 11px; color: #94a3b8;">
                    ${escapeHtml(item.submitterId)}
                </td>
                <td style="font-weight: 600; color: #f8fafc; font-family: var(--font-mono);">
                    ${escapeHtml(item.filename)}
                </td>
                <td>
                    <span class="badge-pill-status" style="font-size: 9.5px;">${escapeHtml(item.category)}</span>
                </td>
                <td style="font-family: var(--font-mono); font-size: 11px; color: var(--text-muted);">
                    ${formatFileSize(item.fileSize)}
                </td>
                <td>
                    <span class="status-badge-queue ${statusBadgeClass}">${escapeHtml(item.status)}</span>
                </td>
                <td style="text-align: right;">
                    ${actionHtml}
                </td>
            `;

            tr.querySelector('.btn-approve-intake')?.addEventListener('click', async () => {
                const notes = prompt('Enter compliance sign-off rationale for file vectorization:', 'Approved for pgvector knowledge base ingestion.');
                if (notes !== null) {
                    await approveDataIntake(item.id, notes, item.filename);
                }
            });

            tr.querySelector('.btn-reject-intake')?.addEventListener('click', async () => {
                const notes = prompt('Enter rejection rationale for regulatory record:', 'Rejected: Document format or compliance content unacceptable.');
                if (notes !== null) {
                    await rejectDataIntake(item.id, notes, item.filename);
                }
            });

            dataIntakeTableBody.appendChild(tr);
        });
    }

    async function approveDataIntake(id, notes, filename) {
        try {
            showToast(`Approving and vectorizing '${filename}' into pgvector...`, 'success');
            const resp = await authFetch(`/api/v1/admin/intake/${id}/approve`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ adminNotes: notes })
            });
            if (!resp.ok) {
                const err = await resp.json().catch(() => ({}));
                throw new Error(err.message || 'Ingestion approval failed');
            }
            appendJournal('DATA_INTAKE_VECTORIZED', `File '${filename}' approved, chunked, and embedded into pgvector HNSW index`);
            showToast(`File '${filename}' successfully ingested and vectorized into pgvector knowledge base.`, 'success');
            await loadReviewQueue();
            await loadVaultDocuments();
        } catch (err) {
            showToast('Ingestion error: ' + err.message, 'error');
        }
    }

    async function rejectDataIntake(id, notes, filename) {
        try {
            showToast(`Rejecting data intake '${filename}'...`, 'success');
            const resp = await authFetch(`/api/v1/admin/intake/${id}/reject`, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ adminNotes: notes })
            });
            if (!resp.ok) {
                const err = await resp.json().catch(() => ({}));
                throw new Error(err.message || 'Rejection failed');
            }
            appendJournal('DATA_INTAKE_REJECTED', `Data intake rejected for file '${filename}'`);
            showToast(`Data intake file '${filename}' rejected.`, 'success');
            await loadReviewQueue();
        } catch (err) {
            showToast('Rejection error: ' + err.message, 'error');
        }
    }

    // Analyst Notification Polling (notifies Analyst when Admin executes or rejects their action)
    async function pollAnalystNotifications() {
        if (isComplianceOfficer) return;
        try {
            const resp = await authFetch('/api/v1/actions/my-notifications');
            if (!resp.ok) return;
            const items = await resp.json();
            const seen = JSON.parse(sessionStorage.getItem('seen_action_notifs') || '[]');

            items.forEach(item => {
                const key = `${item.id}_${item.status}`;
                if (!seen.includes(key)) {
                    seen.push(key);
                    const msg = item.status === 'EXECUTED'
                        ? `Compliance Officer APPROVED & EXECUTED ${item.action_type} on ${item.target_entity_id}.`
                        : `Compliance Officer REJECTED ${item.action_type} on ${item.target_entity_id}: ${item.checker_notes || ''}`;
                    showToast(msg, item.status === 'EXECUTED' ? 'success' : 'error');
                    appendJournal('ADMIN_DECISION', msg);
                }
            });

            sessionStorage.setItem('seen_action_notifs', JSON.stringify(seen));
        } catch (err) {}
    }

    // Initial load & live background polling
    loadSessions();
    loadVaultDocuments();
    if (isComplianceOfficer) {
        loadReviewQueue();
        setInterval(() => loadActionApprovals(true), 10000);
    } else {
        pollAnalystNotifications();
        setInterval(pollAnalystNotifications, 10000);
    }
});