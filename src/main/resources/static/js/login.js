document.addEventListener('DOMContentLoaded', () => {
    const loginForm = document.getElementById('loginForm');
    const emailInput = document.getElementById('email');
    const passwordInput = document.getElementById('password');
    const rememberMeInput = document.getElementById('rememberMe');
    const btnTogglePassword = document.getElementById('btnTogglePassword');
    const submitBtn = document.getElementById('submitBtn');
    const loginErrorBanner = document.getElementById('loginErrorBanner');
    const selectedRoleInput = document.getElementById('selectedRole');
    const roleButtons = document.querySelectorAll('.role-option');

    let selectedProfile = 'compliance';

    // Role Selector Toggle (Admin vs Analyst)
    roleButtons.forEach(btn => {
        btn.addEventListener('click', () => {
            selectedProfile = btn.dataset.role || 'compliance';
            if (selectedRoleInput) selectedRoleInput.value = selectedProfile;

            roleButtons.forEach(b => {
                const isActive = b === btn;
                b.classList.toggle('active', isActive);
                b.setAttribute('aria-pressed', String(isActive));
            });

            if (emailInput) {
                emailInput.placeholder = selectedProfile === 'analyst'
                    ? 'david.chen@institutional-bank.com'
                    : 'sarah.jenkins@institutional-bank.com';
            }
        });
    });

    // Restore remembered email if previously saved
    const savedEmail = localStorage.getItem('autoquery_remembered_email');
    if (savedEmail && emailInput) {
        emailInput.value = savedEmail;
        if (rememberMeInput) rememberMeInput.checked = true;
    }

    // Show / Hide Password Toggle
    btnTogglePassword?.addEventListener('click', () => {
        const isHidden = passwordInput.type === 'password';
        passwordInput.type = isHidden ? 'text' : 'password';
        btnTogglePassword.innerHTML = isHidden
            ? '<i data-lucide="eye-off" style="width: 15px; height: 15px;"></i>'
            : '<i data-lucide="eye" style="width: 15px; height: 15px;"></i>';
        if (window.lucide) lucide.createIcons();
    });

    function showLoginError(msg) {
        if (!loginErrorBanner) return;
        loginErrorBanner.textContent = msg;
        loginErrorBanner.style.display = 'block';
    }

    function clearLoginError() {
        if (!loginErrorBanner) return;
        loginErrorBanner.style.display = 'none';
        loginErrorBanner.textContent = '';
    }

    loginForm?.addEventListener('submit', async (e) => {
        e.preventDefault();
        clearLoginError();

        const email = emailInput.value.trim();
        const password = passwordInput.value;

        if (!email || !email.includes('@')) {
            showLoginError('Please enter a valid institutional email address.');
            emailInput.focus();
            return;
        }

        if (!password || password.length < 4) {
            showLoginError('Please enter your password.');
            passwordInput.focus();
            return;
        }

        if (rememberMeInput?.checked) {
            localStorage.setItem('autoquery_remembered_email', email);
        } else {
            localStorage.removeItem('autoquery_remembered_email');
        }

        submitBtn.disabled = true;
        submitBtn.innerHTML = '<span>Signing in...</span>';

        try {
            const resp = await fetch('/api/auth/token', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    username: email,
                    password: password,
                    profile: selectedProfile
                })
            });

            if (!resp.ok) {
                throw new Error('Invalid email or password.');
            }

            const data = await resp.json();

            sessionStorage.setItem('autoquery_jwt', data.token);
            sessionStorage.setItem('autoquery_user', data.displayName);
            sessionStorage.setItem('autoquery_roles', JSON.stringify(data.roles));
            sessionStorage.setItem('autoquery_profile', selectedProfile);

            submitBtn.innerHTML = '<span>Redirecting to workstation...</span>';

            setTimeout(() => {
                window.location.href = 'index.html';
            }, 350);

        } catch (err) {
            console.error('Login error:', err);
            showLoginError(err.message || 'Authentication failed. Please try again.');
            submitBtn.disabled = false;
            submitBtn.innerHTML = '<span>Sign In</span><i data-lucide="arrow-right" style="width: 15px; height: 15px;"></i>';
            if (window.lucide) lucide.createIcons();
        }
    });

    // -------------------------------------------------------------------------
    // User Access Request Modal (Maker-Checker Queue)
    // -------------------------------------------------------------------------
    const btnOpenRequestModal = document.getElementById('btnOpenRequestModal');
    const btnNavRequestAccess = document.getElementById('btnNavRequestAccess');
    const btnCloseRequestModal = document.getElementById('btnCloseRequestModal');
    const requestModal = document.getElementById('requestModal');
    const accessRequestForm = document.getElementById('accessRequestForm');
    const reqFullName = document.getElementById('reqFullName');
    const reqEmail = document.getElementById('reqEmail');
    const reqRole = document.getElementById('reqRole');
    const reqJustification = document.getElementById('reqJustification');
    const reqFeedback = document.getElementById('reqFeedback');
    const btnSubmitRequest = document.getElementById('btnSubmitRequest');

    function openRequestModal() {
        requestModal?.classList.add('active');
        if (reqFeedback) reqFeedback.style.display = 'none';
        if (window.lucide) lucide.createIcons();
    }

    btnOpenRequestModal?.addEventListener('click', openRequestModal);
    btnNavRequestAccess?.addEventListener('click', openRequestModal);

    btnCloseRequestModal?.addEventListener('click', () => {
        requestModal?.classList.remove('active');
    });

    requestModal?.addEventListener('click', (e) => {
        if (e.target === requestModal) {
            requestModal.classList.remove('active');
        }
    });

    accessRequestForm?.addEventListener('submit', async (e) => {
        e.preventDefault();
        btnSubmitRequest.disabled = true;
        btnSubmitRequest.innerHTML = '<span>Submitting request...</span>';

        try {
            const resp = await fetch('/api/v1/requests/access', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    fullName: reqFullName.value.trim(),
                    email: reqEmail.value.trim(),
                    requestedRole: reqRole.value,
                    justification: reqJustification.value.trim()
                })
            });

            if (!resp.ok) {
                const errData = await resp.json().catch(() => ({}));
                throw new Error(errData.message || 'Submission rejected with HTTP ' + resp.status);
            }

            const data = await resp.json();
            reqFeedback.style.display = 'block';
            reqFeedback.innerHTML = `
                <strong style="color: #059669;">Request Submitted</strong> &mdash; Reference ID: <code>${data.id}</code><br>
                Status: <strong>PENDING_APPROVAL</strong>. Your request has been routed to the Compliance Officer Review Queue.
            `;
            accessRequestForm.reset();
            btnSubmitRequest.innerHTML = '<span>Request Submitted</span>';

            setTimeout(() => {
                btnSubmitRequest.disabled = false;
                btnSubmitRequest.innerHTML = '<i data-lucide="send" style="width: 14px; height: 14px;"></i><span>Submit Access Request</span>';
                if (window.lucide) lucide.createIcons();
            }, 3000);

        } catch (err) {
            reqFeedback.style.display = 'block';
            reqFeedback.innerHTML = `<span style="color: #dc2626;"><strong>Submission Error:</strong> ${err.message}</span>`;
            btnSubmitRequest.disabled = false;
            btnSubmitRequest.innerHTML = '<i data-lucide="send" style="width: 14px; height: 14px;"></i><span>Submit Access Request</span>';
            if (window.lucide) lucide.createIcons();
        }
    });
});