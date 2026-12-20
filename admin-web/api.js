// One in-memory Auth client. Never let an arbitrary sign-in callback open the dashboard.
let config, client, user, recovering = false;
let recoveryEmail = '';
let signingOut = Promise.resolve();
export const ready = () => Boolean(client?.auth);
export const actor = () => user?.id;
export const email = () => user?.email || '';
export const callback = /(?:^#|&)(?:type=recovery|access_token=|error=)/.test(location.hash)
    || new URLSearchParams(location.search).has('error');

function cleanLink() {
    history.replaceState(null,'',location.pathname);
}

export async function initialize() {
    try {
        const response = await fetch('./config.json', { cache: 'no-store' });
        if (!response.ok) throw Error('config_fetch');
        const raw = await response.json().catch(() => null);
        // Static deployments use config.json; server.mjs supplies the shorter names.
        const url = raw?.supabaseUrl ?? raw?.url;
        const key = raw?.supabaseAnonKey ?? raw?.key;
        if (typeof url !== 'string' || !/^https:\/\/[a-z0-9.-]+\/?$/i.test(url.trim()) ||
            typeof key !== 'string' || !/^sb_publishable_[\w-]+$/.test(key.trim())) {
            throw Error('config_invalid');
        }
        config = { url: url.trim().replace(/\/$/, ''), key: key.trim() };
        if (typeof window.supabase?.createClient !== 'function') throw Error('sdk_missing');
        const recovery = new URLSearchParams(location.hash.slice(1)).get('type') === 'recovery';
        try {
            client = window.supabase.createClient(config.url, config.key, {
                auth: {
                    persistSession: true,
                    autoRefreshToken: true,
                    flowType: 'implicit',
                    detectSessionInUrl: recovery
                }
            });
        } catch {
            throw Error('sdk_init');
        }
        // Await SDK validation before showing the recovery form. Never accept the URL flag alone.
        if (callback) {
            const { data, error } = await client.auth.getSession();
            if (!recovery || error || !data.session?.user?.email) throw Error('invalid_link');
            recovering = true;
            user = data.session.user;
        } else {
            const { data, error } = await client.auth.getSession();
            if (!error && data.session?.user?.id) {
                user = data.session.user;
            }
        }
    } finally {
        if (callback) cleanLink();
    }
}

export async function requestReset(email) {
    await signingOut;
    const {error} = await client.auth.resetPasswordForEmail(email, {
        redirectTo:window.location.origin + window.location.pathname
    });
    if (error && error.code !== 'user_not_found') throw error;
    recoveryEmail = email;
}

export async function verifyRecovery(token) {
    if (!recoveryEmail || recovering || !/^[0-9]{6}$/.test(token)) throw Error('invalid_code');
    const {data,error} = await client.auth.verifyOtp({email:recoveryEmail, token, type:'recovery'});
    if (error) {
        if (error.status === 429 || !error.status || error.status >= 500) throw error;
        throw Error('invalid_code');
    }
    const verified = data.session?.user;
    if (!verified?.id || verified.email?.toLowerCase() !== recoveryEmail.toLowerCase()) {
        logout();
        throw Error('expired');
    }
    user = verified;
    recovering = true;
    recoveryEmail = '';
}

async function requireRecoveryAdmin(id) {
    if (!recovering) throw Error('invalid_link');
    const {data,error} = await client.auth.getSession();
    const session = data.session;
    if (error || session?.user.id !== id) throw Error('expired');
    // This existing read RPC checks profiles.is_admin and require_active(auth.uid()).
    // Discard the result. The dashboard stays locked throughout recovery.
    try {
        const result = await request('/rest/v1/rpc/admin_web_list_products',{},session.access_token);
        if (!Array.isArray(result) || actor() !== id || !recovering) throw Error('expired');
    } catch (error) {
        if (error.status === 403) throw Error('admin_required');
        throw error;
    }
}

async function authenticate(email, password) {
    await signingOut;
    const {data,error} = await client.auth.signInWithPassword({email,password});
    if (error) throw error;
    if (!data.session?.user?.id) throw Error('expired');
    return data.session.user;
}
export async function login(email,password) {
    if (recovering) throw Error('invalid_link');
    user = await authenticate(email,password);
}
export async function updatePassword(password, current) {
    const id = actor();
    if (!id || !email()) throw Error('expired');
    if (current !== undefined) {
        if (recovering || !current || current === password) throw Error('invalid_change');
        const verified = await authenticate(email(),current);
        if (verified.id !== id || actor() !== id) throw Error('expired');
        user = verified;
    } else {
        await requireRecoveryAdmin(id);
    }
    const {data,error} = await client.auth.updateUser({password});
    if (error) throw error;
    if (data.user?.id !== id || actor() !== id) throw Error('expired');
    user = data.user;
    recovering = false;
    cleanLink();
}
// Record only explicit dashboard entry and exit, never refresh, OTP or reauthentication.
async function recordAccess(action, id) {
    try {
        const {data,error} = await client.auth.getSession();
        if (error || !id || data.session?.user.id !== id) return false;
        return await request('/rest/v1/rpc/admin_web_record_access',{p_action:action},
            data.session.access_token,false,4000) === true;
    } catch {
        return false;
    }
}
export const recordLogin = () => recordAccess('LOGIN',actor());

export function logout(explicit = false) {
    const id = actor();
    recoveryEmail = '';
    user = null;
    recovering = false;
    if (!client) return signingOut;
    signingOut = signingOut.then(async () => {
        const logged = !explicit || await recordAccess('LOGOUT',id);
        await client.auth.signOut({scope:'local'}).catch(()=>{});
        return logged;
    });
    return signingOut;
}

async function api(path, body, binary) {
    const id = actor();
    if (!id || recovering) throw Error('expired');
    const {data,error} = await client.auth.getSession();
    const active = data.session;
    if (error || active?.user.id !== id || actor() !== id) throw Error('expired');
    const result = await request(path, body, active.access_token, binary);
    if (actor() !== id) throw Error('expired');
    return result;
}

async function request(path, body, token, binary = false, timeout = 25000) {
    if (!config) throw Error('config');
    const headers = {apikey: config.key};
    if (token) headers.Authorization = 'Bearer ' + token;
    if (body) headers['Content-Type'] = 'application/json';
    const response = await fetch(config.url + path, {
        method: body ? 'POST' : 'GET', body: body && JSON.stringify(body), headers,
        cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(timeout)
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

export const listCategories = () => api('/rest/v1/rpc/admin_web_categories', {});
const commands = {
    USER:'admin_web_manage_user', PRODUCT:'admin_web_manage_product', CATEGORY:'admin_web_manage_category'
};
export async function manage(type, payload) {
    if (!Object.hasOwn(commands,type)) throw Error('invalid_action');
    const result = await api('/rest/v1/rpc/'+commands[type],payload);
    if (!result?.id || (payload.p_id && payload.p_id !== result.id)) throw Error('unknown');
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

export function subscribe(onChange) {
    const channel = client.channel('admin-web-sync');
    for (const table of ['disputes', 'dispute_evidences', 'transactions', 'products', 'profiles', 'categories']) {
        channel.on('postgres_changes', { event: '*', schema: 'public', table }, () => onChange(table));
    }
    channel.subscribe();
    return () => client.removeChannel(channel);
}