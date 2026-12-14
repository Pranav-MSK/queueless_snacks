/* Shared helpers for the Smart Canteen pages. Plain browser JavaScript, no build step. */
const Canteen = (() => {
    const HOME = { STUDENT: 'menu.html', STAFF: 'staff.html', ADMIN: 'admin.html' };
    const ORDER_STATUS_LABEL = {
        ACCEPTED: 'Accepted',
        PREPARING: 'Preparing',
        READY_FOR_PICKUP: 'Ready to Collect',
        COLLECTED: 'Collected',
        CANCELLED: 'Cancelled',
        NO_SHOW: 'No Show'
    };

    const el = (id) => document.getElementById(id);

    function esc(value) {
        return String(value === null || value === undefined ? '' : value)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function money(value) {
        return Number(value || 0).toFixed(2);
    }

    function dateTime(instant) {
        return instant ? new Date(instant).toLocaleString() : '';
    }

    /** The API sends slot times as HH:mm:ss. Show HH:mm. */
    function fmtTime(value) {
        return value ? String(value).slice(0, 5) : '';
    }

    /** Calls the API and throws an Error that carries the server message. */
    async function api(path, options = {}) {
        const opts = { credentials: 'same-origin', ...options };
        if (opts.body && typeof opts.body !== 'string') {
            opts.headers = { 'Content-Type': 'application/json', ...(opts.headers || {}) };
            opts.body = JSON.stringify(opts.body);
        }
        const response = await fetch('/api' + path, opts);
        const text = await response.text();
        let data = null;
        if (text) {
            try {
                data = JSON.parse(text);
            } catch (ignored) {
                data = null;
            }
        }
        if (!response.ok) {
            const error = new Error((data && data.message) || 'Request failed (' + response.status + ')');
            error.status = response.status;
            throw error;
        }
        return data;
    }

    async function currentUser() {
        try {
            return await api('/auth/me');
        } catch (error) {
            if (error.status === 401) {
                return null;
            }
            throw error;
        }
    }

    function message(text, kind = 'error') {
        const node = el('message');
        if (!node) {
            return;
        }
        node.textContent = text || '';
        node.className = 'message ' + (text ? kind : '');
    }

    function renderNav(user) {
        const nav = el('nav');
        if (!nav) {
            return;
        }
        const links = [];
        if (user.role === 'STUDENT') {
            links.push(['menu.html', 'Menu'], ['orders.html', 'My orders']);
        } else if (user.role === 'STAFF') {
            links.push(['staff.html', 'Queue']);
        } else if (user.role === 'ADMIN') {
            links.push(['admin.html', 'Admin'], ['staff.html', 'Queue']);
        }
        nav.innerHTML =
            '<a class="brand" href="' + HOME[user.role] + '">Smart Canteen</a>' +
            '<nav class="nav-links">' +
            links.map(([href, label]) => '<a href="' + href + '">' + label + '</a>').join('') +
            '</nav>' +
            '<span class="who">' + esc(user.name) + ' · ' + esc(user.role) + '</span>' +
            '<button type="button" class="link-button" id="logout">Log out</button>';
        el('logout').addEventListener('click', async () => {
            try {
                await api('/auth/logout', { method: 'POST' });
            } finally {
                location.href = 'index.html';
            }
        });
    }

    /** Sends a visitor without a session to the login page, and stops this page. */
    async function guard(...roles) {
        const user = await currentUser();
        if (!user) {
            const next = location.pathname.split('/').pop() || 'index.html';
            location.href = 'index.html?next=' + encodeURIComponent(next);
            throw new Error('Login required');
        }
        if (roles.length > 0 && !roles.includes(user.role)) {
            document.body.innerHTML =
                '<main class="card"><h1>Not allowed</h1>' +
                '<p class="muted">This page is for ' + esc(roles.join(' or ')) + '.</p>' +
                '<p><a href="' + HOME[user.role] + '">Go to your page</a></p></main>';
            throw new Error('Role not allowed');
        }
        renderNav(user);
        return user;
    }

    function newKey() {
        if (window.crypto && typeof window.crypto.randomUUID === 'function') {
            return window.crypto.randomUUID();
        }
        return 'key-' + Date.now() + '-' + Math.random().toString(16).slice(2);
    }

    function today() {
        const now = new Date();
        return new Date(now.getTime() - now.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
    }

    return { el, esc, money, dateTime, fmtTime, api, currentUser, message, guard, newKey, today, HOME, ORDER_STATUS_LABEL };
})();
