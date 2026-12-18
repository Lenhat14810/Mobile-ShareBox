// Supabase Auth tokens live only in this tab's memory.
let config, session, refreshing;
const configReady = fetch('./config.json').then(r => r.json()).catch(() => null);
export const actor = () => session?.user.id;
export function clearSession() { session = refreshing = null; }

async function request(path, body, token, binary = false) {
    config ??= await configReady;
    if (!config) throw Error('config');
    const headers = {apikey: config.key};
    if (token) headers.Authorization = 'Bearer ' + token;
    if (body) headers['Content-Type'] = 'application/json';
    const response = await fetch(config.url + path, {
        method: body ? 'POST' : 'GET', body: body && JSON.stringify(body), headers,
        cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(25000)
    });
    if (!response.ok) {
        const data = await response.json().catch(() => ({}));
        const error = Error(data.message || data.error_code || 'request');
        error.status = response.status;
        error.code = data.code;
        throw error;
    }
    if (!binary) return response.json();
    const blob = await response.blob();
    if (blob.size > 12 * 1024 * 1024) throw Error('size');
    return blob;
}

export async function login(email, password) {
    session = await request('/auth/v1/token?grant_type=password', {email, password});
}
export function logout() {
    const token = session?.access_token;
    clearSession();
    if (token) request('/auth/v1/logout?scope=local', {}, token).catch(() => {});
}

async function api(path, body, binary) {
    if (!session) throw Error('expired');
    if (session.expires_at * 1000 < Date.now() + 60000) {
        const prior = session;
        refreshing ??= request('/auth/v1/token?grant_type=refresh_token',
            {refresh_token: prior.refresh_token}).then(next => {
            if (session === prior && next.user.id === prior.user.id) session = next;
        }).catch(() => { throw Error('expired'); }).finally(() => { refreshing = null; });
        await refreshing;
        if (!session || session.user.id !== prior.user.id || session === prior) throw Error('expired');
    }
    const active = session;
    const result = await request(path, body, active.access_token, binary);
    if (active.user.id !== actor()) throw Error('expired');
    return result;
}

export async function listCases() {
    try {
        return {items:await api('/rest/v1/rpc/admin_web_disputes',{}), writable:true};
    } catch (error) {
        // An uninstalled extension must not silently bypass the web action guards.
        if (error.code !== 'PGRST202') throw error;
        return {items:await api('/rest/v1/rpc/admin_list_disputes',{}), writable:false};
    }
}

export async function decide(item, action, note, refund, deduction) {
    const result = await api('/rest/v1/rpc/admin_web_dispute_action',{
        p_dispute_id:item.id, p_action:action, p_note:note,
        p_updated_at:item.updated_at, p_version:item.version,
        p_evidence_count:item.evidence.length, p_refund:refund, p_deduction:deduction
    });
    if (result?.id !== item.id || result.status !== action) throw Error('unknown');
}

export function contacts(item) {
    const ids = encodeURIComponent('in.(' + item.owner_id + ',' + item.requester_id + ')');
    return api('/rest/v1/user_settings?select=user_id,phone&user_id=' + ids);
}

export async function attachment(item, evidence) {
    const path = evidence ? evidence.storage_path : item.thumbnail;
    if (!path || !/^[\da-f-]{36}\/[\da-f-]{36}\/[a-zA-Z0-9_-]{1,100}\.(jpg|jpeg|png|webp|pdf)$/.test(path))
        throw Error('path');
    if (evidence && (![item.owner_id,item.requester_id].includes(evidence.submitted_by) ||
        !path.startsWith(item.id + '/' + evidence.submitted_by + '/'))) throw Error('path');
    const bucket = evidence ? 'dispute-evidence' : 'product-media';
    const file = await api('/storage/v1/object/authenticated/' + bucket + '/' + path, undefined, true);
    if (evidence && path.endsWith('.pdf') && file.type === 'application/pdf') return file;
    if (!['image/jpeg','image/png','image/webp'].includes(file.type)) throw Error('format');
    return file;
}

export const activityLog = () => api('/rest/v1/rpc/admin_web_activity_log', {});
export const listUsers = () => api('/rest/v1/rpc/admin_web_list_users', {});
export const listProducts = () => api('/rest/v1/rpc/admin_web_list_products', {});

export async function setVisibility(item, status) {
    const result = await api('/rest/v1/rpc/admin_web_toggle_product_status', {
        p_product_id:item.id, p_status:status, p_updated_at:item.updated_at
    });
    if (result?.id !== item.id || result.status !== status) throw Error('unknown');
}

export async function avatar(user) {
    const prefix = '/storage/v1/object/public/avatar/' + user.id + '/';
    const url = new URL(user.avatar_url);
    if (url.origin !== config.url || !url.pathname.startsWith(prefix) ||
        !/^[\w-]+\.(?:png|jpe?g)$/i.test(url.pathname.slice(prefix.length))) throw Error('path');
    const file = await request(url.pathname, undefined, null, true);
    if (!['image/jpeg','image/png'].includes(file.type)) throw Error('format');
    return file;
}
