import * as api from './api.js';

const $ = id => document.getElementById(id);
const labels = {OPEN:'Chờ xử lý', UNDER_REVIEW:'Đang xem xét', RESOLVED:'Đã giải quyết', REJECTED:'Đã từ chối'};
const commands = {UNDER_REVIEW:'Đánh dấu đang xem xét', RESOLVED:'Giải quyết tranh chấp', REJECTED:'Từ chối khiếu nại'};
const tx = {HOLD:'Tạm giữ', DISPUTED:'Tranh chấp', IN_PROGRESS:'Đang thuê', OVERDUE:'Quá hạn', COMPLETED:'Hoàn thành'};
const date = s => s ? new Date(s).toLocaleString('vi-VN',{dateStyle:'short',timeStyle:'short',timeZone:'Asia/Ho_Chi_Minh'}) : '—';
const day = s => s?.split('-').reverse().join('/') || '—';
const money = n => Number(n).toLocaleString('vi-VN') + ' ₫';
const fold = s => s.toLowerCase().normalize('NFD').replace(/\p{M}/gu,'').replaceAll('đ','d');
const pending = d => ['OPEN','UNDER_REVIEW'].includes(d.status);
const parties = d => d.opened_by === d.owner_id ? ['owner','requester'] : ['requester','owner'];
const name = (d,role) => d[role+'_name']?.trim() || 'Người dùng ShareBox';
const roleLabel = role => role === 'owner' ? 'Chủ đồ' : 'Người thuê';
const ids = {table:new Set(),detail:new Set()};
const size = 12;

let cases = [], writable = false, page = 0, selected, action, saving = false;
let epoch = 0, loading = false, loadingActivity = false, refreshTimer = null;

function el(tag, text, style) {
    const node = document.createElement(tag);
    if (text != null) node.textContent = text;
    if (style) node.className = style;
    return node;
}

let rtTimer = null, stopRealtime = null;
function startRealtime() {
    stopRealtime?.();
    stopRealtime = api.subscribe(() => {
        clearTimeout(rtTimer);
        rtTimer = setTimeout(() => {
            if (!$('dashboard').hidden && !document.querySelector('dialog[open]') && !loading && !saving) {
                refreshView();
            }
        }, 800);
    });
}

function release(set) {
    for (const url of set) URL.revokeObjectURL(url);
    set.clear();
}

function badge(d) { return el('b',labels[d.status] || d.status,'pill '+d.status); }

function errorText(error) {
    if (error.status === 401 || error.message === 'expired') return 'Phiên đã hết hạn. Vui lòng đăng nhập lại.';
    if (error.status === 403) return 'Không đủ quyền xử lý. Hãy kiểm tra tài khoản quản trị.';
    if (error.message === 'unsafe_rejection') return 'Chưa thể từ chối an toàn. Kiểm tra bàn giao, lịch thuê và các khoản bị đóng băng.';
    if (error.message === 'deposit_not_received') return 'Chưa xác nhận nhận đủ tiền cọc. Không thể chia cọc.';
    if (error.message === 'settlement_exists') return 'Đã có khoản tất toán. Hãy kiểm tra lại giao dịch.';
    if (error.status === 409) return 'Hồ sơ đã thay đổi hoặc bị khóa. Đóng hồ sơ và làm mới trước khi tiếp tục.';
    if (error.status === 400) return 'Hãy kiểm tra ghi chú và hai khoản tiền cọc.';
    return 'Không xác nhận được kết quả. Hãy làm mới dữ liệu trước khi thử lại.';
}

function signOut(message='', explicit=false) {
    epoch++;
    clearInterval(refreshTimer);
    refreshTimer = null;
    loading = loadingActivity = false;
    updateRefreshButton();
    logRequest++;
    activities = null;
    const leaving = epoch;
    api.logout(explicit).then(logged => {
        if (explicit && logged === false && leaving === epoch && !$('login').hidden)
            $('loginError').textContent = 'Không ghi được nhật ký đăng xuất. Vui lòng kiểm tra kết nối và cấu hình nhật ký.';
    });
    $('profile').close();
    $('change').elements.username.value = '';
    showAuth('auth');
    for (const id of ['zoom','confirm','detail','editor','reviewChange','eventDetail']) $(id).close();
    selected = null;
    cases = [];
    users = products = categories = null;
    $('eventBody').textContent = $('changeSummary').textContent = '';
    profileIdentity();
    writable = false;
    release(ids.table);
    release(ids.detail);
    for (const id of ['rows','stats','summary','decisionNote','notice','deposit','badge','updatedAt','message','result']) $(id).replaceChildren();
    $('ruling').reset();
    $('decision').reset();
    $('search').value = $('status').value = '';
    $('dashboard').hidden = true;
    $('login').hidden = false;
    $('loginError').textContent = message;
    $('auth').reset();
}

function displayError(error, place) {
    if (error.status === 401 || error.message === 'expired' || error.message === 'admin_required') signOut(errorText(error));
    else $(place).textContent = errorText(error);
}

function updateRefreshButton() {
    const refresh = $('refresh');
    const active = loading || loadingActivity;
    refresh.disabled = active;
    refresh.classList.toggle('spinning', active);
    refresh.setAttribute('aria-busy', String(active));
}

async function reload(success='', entering=false) {
    const request = ++epoch;
    loading = true;
    updateRefreshButton();
    $('message').textContent = '';
    try {
        const [result, people, listings, groups] = await Promise.all([api.listCases(),
            ...[api.listUsers,api.listProducts,api.listCategories].map(fetchList => fetchList().catch(error => {
                if ([401,403].includes(error.status) || error.message === 'expired') throw error;
                return null;
            }))]);
        if (request !== epoch) return;
        const logged = !entering || await api.recordLogin();
        if (request !== epoch) return;
        users = people;
        categories = groups;
        profileIdentity();
        products = listings;
        cases = result.items;
        writable = result.writable;
        $('message').textContent = writable ? success :
            'Chế độ chỉ đọc. Cần cài đặt admin_setup.sql để xử lý và xem đầy đủ hồ sơ.';
        if (!users || !products) $('message').textContent += ($('message').textContent ? ' · ' : '') + 'Thiếu dữ liệu quản trị. Kiểm tra kết nối và admin_users_products.sql.';
        if (!logged) $('message').textContent += ($('message').textContent ? ' · ' : '') + 'Không ghi được nhật ký đăng nhập. Kiểm tra kết nối và cấu hình nhật ký.';
        if (!groups) $('message').textContent += ($('message').textContent ? ' · ' : '') + 'Không tải được danh mục. Kiểm tra migration quản trị.';
        $('login').hidden = true;
        $('dashboard').hidden = false;
        render();
        stampRefresh();
        if (refreshTimer === null) refreshTimer = setInterval(autoRefresh, 30000);
    } catch (error) {
        if (request !== epoch) return;
        writable = false;
        if ($('dashboard').hidden || error.status === 403) signOut(errorText(error));
        else {
            products = users = categories = null;
            displayError(error,'message');
            render();
        }
    } finally {
        if (request === epoch) {
            loading = false;
            updateRefreshButton();
        }
    }
}
$('auth').onsubmit = async event => {
    event.preventDefault();
    const form = event.currentTarget;
    busy(form,true);
    $('loginError').textContent = '';
    try {
        await api.login(form.elements.email.value.trim(),form.elements.password.value);
        view = 'overview';
        $('listingStatus').value = '';
        page = 0;
        await reload('',true);
    } catch (error) {
        signOut(error.status === 400 ? 'Email hoặc mật khẩu không đúng.' : authError(error));
    } finally {
        form.elements.password.value = '';
        busy(form,false);
    }
};
$('logout').onclick = () => signOut('',true);

function refreshView() {
    return view === 'activity' ? loadActivity() : reload();
}

function autoRefresh() {
    if ($('dashboard').hidden || !api.actor() || document.visibilityState !== 'visible'
        || document.querySelector('dialog[open]') || loading || saving || $('refresh').disabled) return;
    refreshView();
}

$('refresh').onclick = refreshView;
const listingLabels = {PUBLISHED:'Đang hiển thị',HIDDEN:'Đã ẩn',DRAFT:'Bản nháp',DELETED:'Đã gỡ'};
const activityLabels = {
    USER_UPDATE:'Cập nhật người dùng', USER_LOCK:'Khóa tài khoản', USER_UNLOCK:'Mở khóa tài khoản',
    USER_ROLE_UPDATE:'Đổi quyền tài khoản', USER_RESTORE:'Hủy yêu cầu xóa tài khoản',
    PRODUCT_UPDATE:'Sửa sản phẩm', PRODUCT_APPROVE:'Duyệt sản phẩm', PRODUCT_HIDE:'Ẩn sản phẩm',
    PRODUCT_RESTORE:'Hiện lại sản phẩm', PRODUCT_DELETE:'Gỡ sản phẩm',
    DISPUTE_UPDATE:'Xem xét tranh chấp', DISPUTE_REJECT:'Từ chối khiếu nại', DISPUTE_RESOLVE:'Giải quyết tranh chấp',
    CATEGORY_CREATE:'Tạo danh mục', CATEGORY_UPDATE:'Sửa danh mục', CATEGORY_DELETE:'Xóa danh mục',
    LOGIN:'Đăng nhập', LOGOUT:'Đăng xuất',
    ACCOUNT:'Tạo tài khoản', LISTING:'Tạo tin', EDIT:'Cập nhật tin', VISIBILITY:'Xóa/Ẩn tin',
    MESSAGE:'Gửi tin nhắn', RENTAL:'Tạo yêu cầu thuê', RENTAL_UPDATE:'Cập nhật giao dịch',
    DISPUTE:'Mở tranh chấp', EVIDENCE:'Gửi bằng chứng', ADMIN:'Admin xử lý'
};
const states = {
    ...listingLabels,...tx, PENDING:'Chờ duyệt', ACCEPTED:'Đã chấp nhận', REJECTED:'Đã từ chối',
    EXPIRED:'Hết hạn', CANCEL_PENDING:'Chờ hủy', CANCELLED:'Đã hủy', UNDER_REVIEW:'Đang xem xét',
    RESOLVED:'Đã giải quyết', ADMIN_WEB_HIDE:'Ẩn tin', ADMIN_WEB_RESTORE:'Hiện lại tin'
};
const clock = new Intl.DateTimeFormat('vi-VN',{
    timeZone:'Asia/Ho_Chi_Minh',hourCycle:'h23', hour:'2-digit',minute:'2-digit',
    day:'2-digit',month:'2-digit',year:'numeric'
});
for (const [kind,label] of Object.entries(activityLabels))
    $('activityType').add(new Option(label,kind));

let activities = null, logMessage = '', logRequest = 0;
function stampRefresh() {
    const {hour, minute, day, month, year} = Object.fromEntries(clock.formatToParts(new Date()).map(p => [p.type, p.value]));
    $('updatedAt').textContent = 'Cập nhật lúc ' + hour + ':' + minute + ' ' + day + '/' + month + '/' + year.slice(-2);
}

async function loadActivity(opening = false) {
    const id = ++logRequest;
    const empty = !Array.isArray(activities) || activities.length === 0;
    loadingActivity = true;
    updateRefreshButton();
    try {
        if (empty) logMessage = 'Đang tải nhật ký…';
        if (opening || empty) render();
        const rows = await api.activityLog();
        if (id !== logRequest) return;
        activities = rows;
        if (view === 'activity') stampRefresh();
        logMessage = 'Chưa có hoạt động.';
    } catch (error) {
        if (id !== logRequest) return;
        if ([401,403].includes(error.status) || error.message==='expired') {
            signOut(errorText(error));
            return;
        }
        if (!empty) return;
        logMessage = error.code === 'PGRST202' ? 'Chưa có RPC nhật ký. Hãy kiểm tra admin_activity_log.sql.' :
            'Không tải được nhật ký. Hãy chọn Làm mới để thử lại.';
    } finally {
        if (id === logRequest) {
            loadingActivity = false;
            updateRefreshButton();
        }
    }
    if (view === 'activity') render();
}
function activityRow(item) {
    const parts = Object.fromEntries(clock.formatToParts(new Date(item.occurred_at)).map(x=>[x.type,x.value]));
    const stamp = parts.hour+':'+parts.minute+' '+parts.day+'/'+parts.month+'/'+parts.year;
    const actor = el('div',item.actor_name || 'Không xác định','actor');
    if (item.actor_email) actor.append(el('small',item.actor_email));
    if (item.role) actor.append(el('b',item.role,item.role==='Admin'?'pill admin':'pill'));
    const row = el('tr',null,'event');
    const ref = {ACCOUNT:'Hồ sơ',MESSAGE:'Hội thoại',DISPUTE:'Giao dịch',EVIDENCE:'Tranh chấp',
        RENTAL:'Giao dịch',RENTAL_UPDATE:'Giao dịch',ADMIN:'Đối tượng'}[item.kind] || 'Tin';
    const detail = el('div');
    const inspect = el('button', 'Chi tiết', 'toggle');
    inspect.onclick = () => showEvent(item);
    detail.append(inspect);
    const kind = el('b',activityLabels[item.kind] || 'Khác','pill kind '+item.kind);
    for (const value of [stamp,actor,kind,detail]) {
        const cell = el('td');
        cell.append(value);
        row.append(cell);
    }
    $('rows').append(row);
}

const titles = {overview:'Tổng quan',cases:'Xử lý tranh chấp',users:'Người dùng',products:'Sản phẩm',categories:'Danh mục',activity:'Nhật ký hoạt động'};
let view = 'overview', users = null, products = null, categories = null;

function tab(next, status='') {
    view = next;
    $('activityType').value = $('userState').value = $('targetType').value = '';
    page = 0;
    $('search').value = $('listingStatus').value = '';
    $('status').value = status;
    if (view==='activity') loadActivity(true);
    else render();
    document.querySelector('.workspace').scrollTop=0;
    $('title').focus({preventScroll:true});
}
for (const key of Object.keys(titles)) $(key+'Tab').onclick = () => tab(key);
$('all').onclick = () => tab('cases');
$('targetType').onchange = $('userState').onchange = $('activityType').onchange = $('search').oninput = $('listingStatus').onchange = $('status').onchange = () => { page=0; render(); };

const targets = {USER:'Người dùng', PRODUCT:'Sản phẩm', CATEGORY:'Danh mục', DISPUTE:'Tranh chấp',
    TRANSACTION:'Giao dịch', MESSAGE:'Tin nhắn', WEB_ADMIN:'Web Admin'};
for (const [value,label] of Object.entries(targets)) $('targetType').add(new Option(label,value));
const fieldNames = {display_name:'Tên hiển thị', title:'Tên sản phẩm',daily_rate:'Giá thuê',
    deposit_amount:'Tiền cọc',category_id:'Danh mục'};

function showEvent(item) {
    const details = item.details || {};
    const targetLabel = targets[item.target_type] || 'Đối tượng';
    let targetInfo = '';
    if (item.target_type === 'WEB_ADMIN') {
        targetInfo = 'Đối tượng: ShareBox Web Admin';
    } else if (item.title) {
        targetInfo = `${targetLabel}: ${item.title}`;
    } else if (item.target_type === 'USER') {
        targetInfo = `Người dùng: ${item.actor_name || item.actor_email || 'Không xác định'}`;
    } else {
        targetInfo = targetLabel;
    }

    const lines = [
        activityLabels[item.kind] || 'Hoạt động',
        date(item.occurred_at),
        [item.actor_name, item.actor_email].filter(Boolean).join(' · '),
        targetInfo
    ];
    if ((details.from != null || details.to != null) && details.from !== details.to)
        lines.push((fieldNames[details.field] || 'Thay đổi')+' · '+[details.from,details.to]
            .map(x=>x==null?'—':states[x] || x).join(' → '));
    for (const [key,values] of Object.entries(details.fields || {}))
        lines.push((fieldNames[key] || key)+' · '+values.map(x=>x ?? '—').join(' → '));
    if (details.description_changed) lines.push('Đã cập nhật mô tả');
    if (details.locked != null) lines.push(details.locked?'Đã khóa tài khoản':'Đã mở khóa tài khoản');
    if (details.active != null) lines.push(details.active?'Đang hoạt động':'Tạm dừng');
    if (details.refund != null) lines.push('Hoàn cọc · '+money(details.refund));
    if (details.deduction != null) lines.push('Khấu trừ · '+money(details.deduction));
    if (details.request_id) lines.push('Yêu cầu xóa · '+details.request_id);
    if (details.reason || details.note) lines.push('Ghi chú · '+(details.reason || details.note));
    $('eventBody').textContent = lines.filter(Boolean).join('\n');
    $('eventDetail').showModal();
}
$('closeEvent').onclick = () => $('eventDetail').close();
const moderationErrors = {
    self_action:'Bạn không thể tự khóa hoặc đổi quyền của mình.',
    invalid_lock:'Không thể khóa quản trị viên. Kiểm tra lại trạng thái tài khoản.',
    pending_deletion:'Tài khoản đang chờ xóa.',expired_request:'Yêu cầu xóa đã hết hạn hoặc đã được xử lý.',
    listing_in_use:'Không thể gỡ tin hoặc đổi giá khi còn giao dịch, lịch thuê, tranh chấp hoặc tiền chưa tất toán.',
    inactive_category:'Hãy chọn danh mục đang hoạt động.',category_in_use:'Không thể xóa danh mục còn sản phẩm. Hãy tạm dừng danh mục.',
    invalid_product:'Kiểm tra thông tin sản phẩm, giá thuê và tiền cọc.',invalid_category:'Kiểm tra tên và mô tả danh mục.',
    invalid_name:'Hãy nhập tên mới hợp lệ.',reason_required:'Vui lòng nhập lý do.',
    busy_account:'Tài khoản đang được xử lý. Hãy thử lại sau.'
};

function icon(name) {
    const ns='http://www.w3.org/2000/svg';
    const svg=document.createElementNS(ns,'svg');
    svg.setAttribute('aria-hidden','true');
    svg.classList.add('icon');
    const use=document.createElementNS(ns,'use');
    use.setAttribute('href','#icon-'+name);
    svg.append(use);
    return svg;
}

// A shared overlay stays outside the horizontally scrolling table.
const tip=$('actionTip');
let tipAnchor;

function hideTip() {
    tipAnchor=null;
    tip.classList.remove('visible');
}

function showTip(button) {
    if (!button || button.disabled || tipAnchor===button) return;
    const rail=button.closest('aside');
    if (rail && !matchMedia('(max-width: 900px)').matches) return;
    tipAnchor=button;
    tip.textContent=button.dataset.tip;
    const rect=button.getBoundingClientRect();
    const width=tip.offsetWidth, height=tip.offsetHeight;
    const x=rail ? rect.right+10 : rect.left+(rect.width-width)/2;
    const y=rail ? rect.top+(rect.height-height)/2 :
        rect.top>height+12 ? rect.top-height-7 : rect.bottom+7;
    tip.style.left=Math.max(6,Math.min(x,document.documentElement.clientWidth-width-6))+'px';
    tip.style.top=Math.max(6,Math.min(y,innerHeight-height-6))+'px';
    tip.classList.add('visible');
}
$('dashboard').addEventListener('pointerover',e=>{
    if (e.pointerType!=='touch') showTip(e.target.closest('[data-tip]'));
});
$('dashboard').addEventListener('pointerout',e=>{
    if (tipAnchor && !tipAnchor.contains(e.relatedTarget)) hideTip();
});
$('dashboard').addEventListener('focusin',e=>{
    if (e.target.matches('[data-tip]:focus-visible')) showTip(e.target);
});
$('dashboard').addEventListener('focusout',hideTip);
document.addEventListener('pointerdown',hideTip,true);
document.addEventListener('keydown',e=>{if(e.key==='Escape') hideTip();});
document.addEventListener('scroll',hideTip,true);
window.addEventListener('resize',hideTip);
window.addEventListener('blur',hideTip);

const actionIcons = {
    CATEGORY_UPDATE:['edit','blue'], CATEGORY_DELETE:['trash','red'],
    USER_UPDATE:['edit','blue'], USER_RESTORE:['restore','blue'],
    USER_LOCK:['lock','red'], USER_UNLOCK:['unlock','green'],
    PRODUCT_UPDATE:['edit','blue'],
    PRODUCT_HIDE:['hidden','amber'], PRODUCT_RESTORE:['eye','blue'], PRODUCT_DELETE:['trash','red']
};

function controls(type,item) {
    const box = el('div',null,'rowActions');
    function add(code,title) {
        const [symbol,tone]=code==='USER_ROLE_UPDATE'
            ? (item.is_admin ? ['revoke','amber'] : ['shield','purple']) : actionIcons[code];
        const button=el('button',null,'iconAction '+tone);
        button.type='button';
        button.dataset.tip=title;
        button.setAttribute('aria-label',title);
        button.setAttribute('aria-haspopup','dialog');
        button.append(icon(symbol));
        button.onclick = () => edit(type,item,code);
        box.append(button);
    }
    if (type==='CATEGORY') {
        add('CATEGORY_UPDATE','Sửa');
        add('CATEGORY_DELETE','Xóa');
    } else if (type==='USER') {
        if (item.disabled) return el('small','Không khả dụng');
        if (item.deletion_pending) {
            box.append(el('small',item.request_id?'Chờ xóa · '+date(item.scheduled_purge_at):'Đang xóa'));
            if (item.request_id && Date.parse(item.scheduled_purge_at)>Date.now() && item.id!==api.actor())
                add('USER_RESTORE','Hủy yêu cầu xóa');
        } else if (item.updated_at) {
            add('USER_UPDATE','Sửa tên');
            if (item.id!==api.actor()) {
                if (!item.is_admin) add(item.locked?'USER_UNLOCK':'USER_LOCK',item.locked?'Mở khóa':'Khóa');
                if (!item.locked) add('USER_ROLE_UPDATE',item.is_admin?'Thu hồi quyền Admin':'Cấp quyền Admin');
            }
            if (item.locked) box.append(el('small','Đã khóa'));
        }
    } else if (item.status!=='DELETED') {
        if (item.status!=='DRAFT') add('PRODUCT_UPDATE','Sửa');
        if (item.status==='PUBLISHED') add('PRODUCT_HIDE','Ẩn tin');
        if (item.can_restore) add('PRODUCT_RESTORE','Hiện tin');
        add('PRODUCT_DELETE','Gỡ tin');
    }
    return box.childElementCount?box:el('small','—');
}

function categoryRow(item) {
    const row=el('tr');
    for (const value of [item.name,item.description || '—',item.uses,
        el('b',item.is_active?'Hoạt động':'Tạm dừng',item.is_active?'pill PUBLISHED':'pill HIDDEN'),
        controls('CATEGORY',item)]) {
        const cell=el('td'); cell.append(value); row.append(cell);
    }
    $('rows').append(row);
}

let change = null;
$('addCategory').onclick = () => edit('CATEGORY',{},'CATEGORY_CREATE');

function edit(type,item,code) {
    if (loading || saving) return;
    const form=$('manage'), fields=$('editFields');
    fields.replaceChildren();
    form.reset();
    $('editError').textContent='';
    $('editorTitle').textContent=activityLabels[code];
    const outcome = {
        USER_ROLE_UPDATE:item.is_admin?'Admin → User':'User → Admin',
        USER_LOCK:'Chặn truy cập ShareBox và thu hồi các phiên hiện tại.',
        USER_RESTORE:'Hủy lịch xóa và khôi phục các tin được ẩn do yêu cầu này.',
        PRODUCT_DELETE:'Gỡ vĩnh viễn khỏi danh mục. Lịch sử giao dịch được giữ lại.',
        CATEGORY_DELETE:'Chỉ xóa danh mục không còn sản phẩm.'
    }[code];
    $('editorTarget').textContent=[item.display_name || item.title || item.name,item.email,item.id,outcome].filter(Boolean).join('\n');
    function field(key,label,value,max,kind='text') {
        const wrap=el('label',label);
        const input=el(kind==='textarea'?'textarea':kind==='select'?'select':'input');
        input.name=key;
        input.required=true;
        if (kind==='number') { input.type='number'; input.min=key==='p_price'?1:0; input.max=9999999999; input.step=1; }
        if (max) input.maxLength=max;
        if (kind!=='select') input.value=value ?? '';
        wrap.append(input); fields.append(wrap);
        return input;
    }
    if (code==='USER_UPDATE') field('p_name','Tên hiển thị',item.display_name,80);
    if (code==='PRODUCT_UPDATE') {
        field('p_title','Tên sản phẩm',item.title,150);
        field('p_description','Mô tả',item.description,4000,'textarea');
        field('p_price','Giá thuê mỗi ngày (₫)',item.price,null,'number');
        field('p_deposit','Tiền cọc (₫)',item.deposit,null,'number');
        const select=field('p_category','Danh mục',null,null,'select');
        select.add(new Option('Chọn danh mục',''));
        for (const c of categories || []) if (c.is_active) select.add(new Option(c.name,c.id,false,c.id===item.category_id));
    }
    if (code==='CATEGORY_CREATE' || code==='CATEGORY_UPDATE') {
        field('p_name','Tên danh mục',item.name,80);
        field('p_description','Mô tả',item.description,500,'textarea').required=false;
        const active=field('p_active','Trạng thái',null,null,'select');
        active.add(new Option('Hoạt động','true'));
        active.add(new Option('Tạm dừng','false',false,item.is_active===false));
    }
    change={type,code,item};
    $('editor').showModal();
}

$('closeEditor').onclick = () => $('editor').close();
$('editor').onclose = () => {
    change=null; $('editFields').replaceChildren(); $('editorTarget').textContent=''; $('editReason').value='';
};
$('backChange').onclick = () => $('reviewChange').close();
$('reviewChange').oncancel = event => { if (saving) event.preventDefault(); };
$('manage').onsubmit = e => {
    e.preventDefault();
    if (!change || saving) return;
    const {item,code}=change;
    const payload={p_action:code,p_id:item.id || null,p_version:item.updated_at ?? item.version ?? null,
        p_reason:$('editReason').value.trim()};
    if (!payload.p_reason) { $('editError').textContent=moderationErrors.reason_required; return; }
    if (code==='USER_RESTORE') payload.p_request=item.request_id;
    const lines=[activityLabels[code],$('editorTarget').textContent];
    for (const input of $('editFields').querySelectorAll('input,textarea,select')) {
        payload[input.name]=input.type==='number'?input.valueAsNumber:
            input.name==='p_active'?input.value==='true':input.value.trim();
        lines.push(input.parentElement.firstChild.textContent+' · '+(input.selectedOptions?.[0]?.text || input.value));
    }
    lines.push('Lý do · '+payload.p_reason);
    change.payload=payload;
    $('changeSummary').textContent=lines.join('\n');
    $('reviewChange').showModal();
};
$('commitChange').onclick = async () => {
    if (saving || !change?.payload) return;
    const {type,payload}=change;
    saving=$('commitChange').disabled=$('backChange').disabled=true;
    try {
        await api.manage(type,payload);
        $('editor').close();
        await reload('Đã lưu · '+activityLabels[payload.p_action]);
    } catch (error) {
        if (error.status===401 || error.message==='expired') return signOut(errorText(error));
        $('editError').textContent=moderationErrors[error.message] ||
            (error.code==='23505'?'Tên danh mục đã tồn tại.':error.code==='PGRST202'?'Chưa cài đặt RPC quản trị.':
                error.status===400?'Dữ liệu chưa hợp lệ. Vui lòng kiểm tra lại các trường.':errorText(error));
    } finally {
        $('reviewChange').close();
        $('changeSummary').textContent='';
        saving=$('commitChange').disabled=$('backChange').disabled=false;
    }
};

function directoryRow(item, isUser) {
    const row = el('tr');
    const title = isUser ? item.display_name || 'Người dùng ShareBox' : item.title;
    const thumb = el('div',isUser ? title.trim().slice(0,1).toUpperCase() : '—',isUser?'thumb avatar':'thumb');
    const identity = el('div',null,'product');
    identity.append(thumb,el('strong',title));
    identity.title = item.id;
    const cells = isUser ?
        [identity,item.email,item.phone,el('b',item.is_admin?'Admin':'User',item.is_admin?'pill admin':'pill'),date(item.created_at),controls('USER',item)] :
        [identity,money(item.price),item.owner_name,el('b',listingLabels[item.status],'pill '+item.status),date(item.created_at),controls('PRODUCT',item)];
    for (const value of cells) {
        const cell = el('td');
        cell.append(value || '—');
        row.append(cell);
    }
    $('rows').append(row);
    if (isUser ? item.avatar_url : item.thumbnail) picture(thumb,item,null,isUser);
}
$('prev').onclick = () => { page--; render(); };
$('next').onclick = () => { page++; render(); };

async function picture(target, d, evidence, avatar=false) {
    try {
        const data = avatar ? await api.avatar(d) : await api.attachment(d,evidence);
        if (!target.isConnected) return;
        const url = URL.createObjectURL(data);
        (evidence ? ids.detail : ids.table).add(url);
        if (data.type === 'application/pdf') {
            const link = el('a','Tải bằng chứng PDF','download');
            link.href = url;
            link.download = 'bang-chung.pdf';
            target.append(link);
            return;
        }
        const image = el('img');
        image.alt = evidence ? 'Phóng to bằng chứng' : '';
        image.src = url;
        image.onerror = () => {target.textContent = evidence ? 'Ảnh không hợp lệ' : '—';};
        if (evidence) {
            const button = el('button');
            button.append(image);
            button.onclick = () => { $('photo').src = url; $('zoom').showModal(); };
            target.append(button);
        } else target.replaceChildren(image);
    } catch {
        if (evidence) target.append(el('small','Tệp không có sẵn hoặc bạn chưa được cấp quyền đọc.'));
    }
}

function render() {
    hideTip();
    const overview = view === 'overview', isUser = view === 'users', isProduct = view === 'products';
    const log = view === 'activity';
    const category = view==='categories';
    const directory = isUser || isProduct || log || category;
    $('categoryHead').hidden=$('addCategory').hidden=!category;
    $('addCategory').disabled=!categories;
    $('userState').hidden=!isUser;
    $('targetType').hidden=!log;
    $('activityHead').hidden = $('activityType').hidden = !log;
    $('title').textContent = titles[view];
    for (const key of Object.keys(titles)) {
        const button = $(key+'Tab');
        if (view === key) button.setAttribute('aria-current','page');
        else button.removeAttribute('aria-current');
    }
    $('stats').hidden = $('recent').hidden = !overview;
    $('tools').hidden = overview;
    $('userHead').hidden = !isUser;
    $('productHead').hidden = $('listingStatus').hidden = !isProduct;
    $('caseHead').hidden = $('status').hidden = directory;
    $('records').setAttribute('aria-label',directory ? titles[view] : 'Tranh chấp cho thuê');
    const hint = category ? 'Tìm danh mục…' : log ? 'Tìm tên, email, lý do hoặc mã đối tượng…' : isUser ? 'Tìm tên, email, số điện thoại…' : isProduct ? 'Tìm sản phẩm, chủ đồ…' : 'Tìm mã, tên, sản phẩm, lý do…';
    $('search').placeholder = hint;
    $('search').setAttribute('aria-label',hint);
    const openCount = cases.filter(pending).length;
    $('badge').textContent = openCount;
    $('badge').classList.toggle('alert', openCount > 0);
    $('stats').replaceChildren();
    function stat(label,count,go,symbol) {
        const card = el('button',label);
        card.append(el('strong',count ?? '—'),icon(symbol));
        card.onclick = go;
        $('stats').append(card);
    }
    stat('Tổng người dùng',users?.length,()=>tab('users'),'user');
    stat('Tổng sản phẩm',products?.length,()=>tab('products'),'box');
    for (const [key,label] of Object.entries(labels))
        stat(label,cases.filter(d=>d.status===key).length,()=>tab('cases',key),
            {OPEN:'clock',UNDER_REVIEW:'review',RESOLVED:'check',REJECTED:'reject'}[key]);
    const query = fold($('search').value.trim());
    const status = $(isProduct ? 'listingStatus' : 'status').value;
    const data = category ? categories : log ? activities : isUser ? users : isProduct ? products : cases;
    const filtered = (data || []).filter(d => {
        if (overview) return pending(d);
        if (category) return fold([d.id,d.name,d.description].join(' ')).includes(query);
        if (isUser && $('userState').value && !($('userState').value==='locked'?d.locked:d.deletion_pending)) return false;
        if (log) return (!$('targetType').value || $('targetType').value===d.target_type)
            && (!$('activityType').value || $('activityType').value===d.kind)
            && fold([d.actor_name || 'Không xác định',d.actor_email,d.target_id,d.admin_id,d.details?.reason,d.details?.note].join(' ')).includes(query);
        if (status && d.status !== status) return false;
        const fields = isUser ? [d.id,d.display_name,d.email,d.phone] :
            isProduct ? [d.id,d.title,d.owner_name] :
            [d.id,d.transaction_id,d.title,d.owner_name,d.requester_name,d.reason,d.description];
        return fold(fields.join(' ')).includes(query);
    });
    release(ids.table);
    $('rows').replaceChildren();
    page = Math.max(0,Math.min(page,Math.ceil(filtered.length/size)-1));
    const start = page*size;
    for (const d of filtered.slice(start,start+size)) {
        if (log) { activityRow(d); continue; }
        if (category) { categoryRow(d); continue; }
        if (directory) { directoryRow(d,isUser); continue; }
        const row = el('tr',null,'case');
        const open = el('button','#'+d.id.slice(0,8));
        open.title = d.id;
        open.setAttribute('aria-label','Mở tranh chấp '+d.id);
        const rental = el('small','GD '+d.transaction_id.slice(0,8));
        rental.title = d.transaction_id;
        const [reporter,other] = parties(d);
        const thumb = el('div','—','thumb');
        const product = el('div',null,'product');
        product.append(thumb,el('strong',d.title));
        for (const group of [[open,rental],[el('span',name(d,reporter)),el('small',name(d,other))],
            [product],[el('span',d.reason),el('small',d.description)],[badge(d)],[date(d.created_at)]]) {
            const cell = el('td');
            cell.append(...group);
            row.append(cell);
        }
        row.onclick = () => showDetail(d);
        $('rows').append(row);
        if (d.thumbnail) picture(thumb,d);
    }
    $('empty').hidden = filtered.length > 0;
    $('empty').textContent = !data ? 'Không tải được danh sách. Hãy kiểm tra cấu hình và làm mới.' : overview ? 'Không có tranh chấp đang chờ xử lý.' : 'Không có hồ sơ phù hợp.';
    $('result').textContent = filtered.length ? (start+1)+'–'+Math.min(start+size,filtered.length)+' / '+filtered.length+' hồ sơ' : data ? '0 hồ sơ' : '—';
    if (log) {
        $('empty').textContent = data?.length ? 'Không tìm thấy hoạt động phù hợp.' : logMessage;
        $('result').textContent = data ? filtered.length+' hoạt động · Trang '+(page+1)+'/'+Math.max(1,Math.ceil(filtered.length/size)) : '—';
    }
    $('prev').disabled = page===0;
    $('next').disabled = start+size>=filtered.length;
}

function showDetail(d) {
    selected = d;
    const box = $('summary');
    box.replaceChildren(badge(d),el('h3',d.title),el('p','Mã tranh chấp · '+d.id),
        el('p','Giao dịch · '+d.transaction_id),el('p','Ngày tạo · '+date(d.created_at)),
        el('h3',d.reason),el('p',d.description),el('h3','Thông tin thuê'),
        el('p',day(d.start_date)+' – '+day(d.end_date)+' · '+(tx[d.transaction_status] || d.transaction_status)),
        el('p','Tiền thuê '+money(d.rental_fee)+' · Tiền cọc '+money(d.deposit_amount)),el('h3','Các bên liên quan'));
    const people = el('div',null,'grid');
    const phones = new Map();
    for (const role of parties(d)) {
        const person = el('div');
        const uid = d[role+'_id'];
        const phone = el('small','Số điện thoại không có sẵn');
        phones.set(uid,phone);
        person.append(el('b',name(d,role)),el('p',roleLabel(role)+(uid===d.opened_by?' · Người báo':'')),phone);
        people.append(person);
    }
    box.append(people,el('h3','Bằng chứng ('+d.evidence.length+')'));
    api.contacts(d).then(rows => {
        if (selected !== d) return;
        for (const r of rows) if (phones.has(r.user_id) && r.phone)
            phones.get(r.user_id).textContent = 'SĐT · '+r.phone;
    }).catch(() => {}); // Owner-only RLS is expected. Never elevate to read contact data.
    if (!d.evidence.length) box.append(el('p','Chưa có bằng chứng đính kèm.'));
    for (const e of d.evidence) {
        const group = el('div',null,'evidence');
        const role = e.submitted_by===d.owner_id ? 'owner' : 'requester';
        group.append(el('b',name(d,role)+' · '+roleLabel(role)),el('small',date(e.created_at)));
        if (e.description) group.append(el('p',e.description));
        box.append(group);
        if (e.storage_path) picture(group,d,e);
    }
    box.append(el('h3','Lịch sử xử lý'));
    const history = d.history || [];
    for (const event of history) {
        const entry = el('div',null,'history');
        entry.append(el('b',labels[event.action]),el('small',(event.admin || 'Quản trị viên')+' · '+date(event.at)),el('p',event.note));
        box.append(entry);
    }
    if (d.resolution && !history.some(e => e.action===d.status && e.note===d.resolution))
        box.append(el('p',d.resolution),el('small',date(d.resolved_at)));
    if (d.status === 'RESOLVED') box.append(el('p','Hoàn cọc '+money(d.refund)+' · Khấu trừ '+money(d.deduction)));
    if (!d.resolution && !history.length) box.append(el('p','Chưa có ghi chú xử lý.'));
    $('decision').reset();
    const conflict = [d.owner_id,d.requester_id].includes(api.actor());
    $('decision').hidden = !writable || !pending(d) || conflict;
    $('review').hidden = d.status !== 'OPEN';
    $('issue').textContent = conflict ? 'Bạn không thể phân xử giao dịch của mình.' : '';
    $('detail').showModal();
    $('detail').scrollTop = 0;
}
$('close').onclick = () => $('detail').close();
$('detail').onclose = () => {
    selected = null;
    release(ids.detail);
    $('summary').replaceChildren();
    $('decision').reset();
};
$('exitZoom').onclick = () => $('zoom').close();
$('zoom').onclose = () => $('photo').removeAttribute('src');
$('cancel').onclick = () => $('confirm').close();
$('confirm').oncancel = e => { if(saving) e.preventDefault(); };
$('confirm').onclose = () => { $('decisionNote').textContent=''; $('ruling').reset(); };

function confirmAction(next) {
    if (!selected || saving || !writable || !pending(selected)) return;
    if (!$('note').value.trim()) {
        $('issue').textContent='Hãy nhập ghi chú xử lý.';
        $('note').focus();
        return;
    }
    $('issue').textContent = $('invalid').textContent = '';
    action = next;
    $('confirmTitle').textContent = commands[action];
    $('decisionNote').textContent = $('note').value.trim();
    $('notice').textContent = '#'+selected.id.slice(0,8)+' · '+selected.title+'\n'+({
        UNDER_REVIEW:'Giữ nguyên trạng thái đóng băng trong khi xem xét.',
        REJECTED:'Từ chối sẽ cho tiếp tục thuê mà không chia cọc. Hai bên không thể mở lại tranh chấp cho giao dịch này. Chỉ xác nhận nếu không còn lý do tạm giữ. Hệ thống chặn nếu có khoản tiền đang bị đóng băng.',
        RESOLVED:'Phán quyết cuối cùng sẽ hoàn tất giao dịch. Người thuê vẫn cần xác nhận khi nhận tiền hoàn thực tế.'
    })[action];
    $('split').hidden = $('split').disabled = action !== 'RESOLVED';
    $('deposit').textContent = 'Tổng tiền cọc · '+money(selected.deposit_amount);
    $('refund').value = $('deduction').value = Number(selected.deposit_amount)===0?'0':'';
    $('save').className = action==='REJECTED'?'danger':'primary';
    $('confirm').showModal();
}
$('review').onclick = () => confirmAction('UNDER_REVIEW');
$('reject').onclick = () => confirmAction('REJECTED');
$('decision').onsubmit = e => {e.preventDefault();confirmAction('RESOLVED');};

function amount(id) {
    const value = $(id).value;
    return /^[0-9]{1,10}$/.test(value) ? Number(value) : NaN;
}
for (const id of ['refund','deduction']) {
    $(id).oninput = () => {
        const remaining = Number(selected.deposit_amount) - amount(id);
        const valid = Number.isSafeInteger(remaining) && remaining >= 0;
        $(id==='refund'?'deduction':'refund').value = valid ? String(remaining) : '';
        $('invalid').textContent = valid ? '' : 'Nhập số tiền nguyên từ 0 đến tổng tiền cọc.';
    };
}
$('ruling').onsubmit = async e => {
    e.preventDefault();
    if (saving || !selected || !writable) return;
    const item = selected;
    const settle = action==='RESOLVED';
    const refund = settle ? amount('refund') : null;
    const deduction = settle ? amount('deduction') : null;
    if (settle && refund + deduction !== Number(item.deposit_amount)) {
        $('invalid').textContent = 'Tổng hai khoản phải bằng tiền cọc.';
        return;
    }
    saving = $('save').disabled = $('cancel').disabled = $('split').disabled = true;
    try {
        await api.decide(item, action, $('decisionNote').textContent, refund, deduction);
        $('confirm').close();
        $('detail').close();
        await reload('Đã lưu · '+labels[action]+' · #'+item.id.slice(0,8));
    } catch (error) {
        $('confirm').close();
        if (error.status === 409 || !error.status) {
            $('decision').hidden = true;
            writable = false;
            $('message').textContent = 'Cần làm mới trước khi xử lý tiếp.';
        }
        displayError(error,'issue');
    } finally {
        saving = $('save').disabled = $('cancel').disabled = false;
    }
};

let toastTimer, avatarUrl, identityVersion = 0;
function toast(message) {
    clearTimeout(toastTimer);
    $('toast').textContent = message;
    $('toast').hidden = false;
    toastTimer = setTimeout(()=>{ $('toast').hidden = true; },5500);
}

function profileIdentity() {
    const version = ++identityVersion;
    if (avatarUrl) URL.revokeObjectURL(avatarUrl);
    avatarUrl = null;
    const person = users?.find(p=>p.id===api.actor());
    const name = person?.display_name?.trim() || (api.actor() ? 'Quản trị viên' : '');
    $('sideName').textContent = $('adminName').textContent = name;
    $('adminEmail').textContent = api.email();
    const targets = [$('sideAvatar'),$('profileAvatar')];
    for (const node of targets) node.textContent = name.slice(0,1).toUpperCase();
    if (!person?.avatar_url) return;
    api.avatar(person).then(blob=>{
        if (version !== identityVersion) return;
        avatarUrl = URL.createObjectURL(blob);
        for (const node of targets) {
            const image = el('img');
            image.alt = '';
            image.src = avatarUrl;
            node.replaceChildren(image);
        }
    }).catch(()=>{}); // Keep initials when the avatar is unavailable.
}

for (const input of document.querySelectorAll('input[type=password]')) {
    const label = input.parentElement;
    const wrap = el('div',null,'passwordWrap');
    input.id = input.form.id + '-' + input.name;
    label.htmlFor = input.id;
    const toggle = $('eye').content.firstElementChild.cloneNode(true);
    toggle.setAttribute('aria-label','Hiện mật khẩu · '+label.textContent);
    toggle.setAttribute('aria-controls',input.id);
    toggle.onclick = () => {
        input.type = input.type === 'password' ? 'text' : 'password';
        toggle.setAttribute('aria-pressed',String(input.type === 'text'));
    };
    label.classList.add('secretLabel');
    label.after(wrap);
    wrap.append(input,toggle);

}

function resetForm(form) {
    form.reset();
    for (const button of form.querySelectorAll('.eye')) {
        $(button.getAttribute('aria-controls')).type = 'password';
        button.setAttribute('aria-pressed','false');
    }
}

function passwordError(value) {
    if (Array.from(value).length < 8) return 'Mật khẩu cần ít nhất 8 ký tự.';
    if (!/[A-Z]/.test(value)) return 'Mật khẩu cần ít nhất một chữ hoa (A-Z).';
    if (!/[a-z]/.test(value)) return 'Mật khẩu cần ít nhất một chữ thường (a-z).';
    if (!/[0-9]/.test(value)) return 'Mật khẩu cần ít nhất một chữ số (0–9).';
    if (!/[!-/:-@\[-`{-~]/.test(value)) return 'Mật khẩu cần ít nhất một ký tự đặc biệt, ví dụ: !, @, #.';
    return '';
}

let resendTimer = null, resendUntil = 0, resetEmail = '';
function stopCooldown() {
    clearInterval(resendTimer);
    resendTimer = null;
    resendUntil = 0;
    $('resend').textContent = 'Gửi lại mã';
    $('resend').disabled = $('reset').getAttribute('aria-busy') === 'true';
}

function tickCooldown() {
    const seconds = Math.ceil((resendUntil - Date.now()) / 1000);
    if (seconds <= 0) return stopCooldown();
    $('resend').disabled = true;
    $('resend').textContent = 'Gửi lại mã ('+seconds+'s)';
}

function startCooldown() {
    stopCooldown();
    resendUntil = Date.now() + 60000;
    tickCooldown();
    resendTimer = setInterval(tickCooldown,1000);
}
document.addEventListener('visibilitychange',()=>{
    if (!document.hidden && resendTimer !== null) tickCooldown();
});
$('resend').onclick = async () => {
    const form = $('reset');
    if (!resetEmail || $('resend').disabled || $('resend').hidden || Date.now() < resendUntil) return;
    busy(form,true);
    $('resend').textContent = 'Đang gửi…';
    $('resetError').textContent = $('resendFeedback').textContent = '';
    try {
        await api.requestReset(resetEmail);
        startCooldown();
        form.elements.otp.value = '';
        $('resendFeedback').textContent = 'Nếu tài khoản tồn tại, mã mới đã được gửi. Vui lòng kiểm tra hộp thư.';
    } catch (error) {
        $('resetError').textContent = authError(error);
        stopCooldown();
    } finally {
        busy(form,false);
        form.elements.otp.focus();
    }
};

function showAuth(id) {
    stopCooldown();
    resetEmail = '';
    $('resend').hidden = true;
    $('resendFeedback').textContent = '';
    for (const form of $('login').querySelectorAll('form')) {
        form.hidden = form.id !== id;
        resetForm(form);
    }
    for (const field of ['loginError','requestFeedback','resetError','resetAccount']) $(field).textContent = '';
}

function showReset(email, needsCode) {
    showAuth('reset');
    if (needsCode) {
        resetEmail = email;
        $('resend').hidden = false;
        startCooldown();
    }
    $('otpField').hidden = $('anotherCode').hidden = !needsCode;
    $('resetAccount').textContent = needsCode
        ? 'Nếu tài khoản tồn tại, mã đã được gửi đến '+email+'. Kiểm tra cả thư rác.'
        : email;
    const form = $('reset');
    form.querySelector('fieldset').disabled = false;
    form.querySelector('[type=submit]').disabled = false;
    (needsCode ? form.elements.otp : form.elements.next).focus();
}
$('anotherCode').onclick = () => {
    api.logout();
    showAuth('requestReset');
    $('requestReset').elements.email.focus();
};

function busy(form,on) {
    form.setAttribute('aria-busy',String(on));
    for (const control of form.querySelectorAll('button,input')) control.disabled = on;
    if (form.id==='reset' && !on && resendTimer !== null) tickCooldown();
    const button = form.querySelector('[type=submit]');
    button.dataset.title ||= button.textContent;
    button.textContent = on ? 'Đang xử lý…' : button.dataset.title;
}

function authError(error) {
    if (error.message === 'invalid_code') return 'Mã xác minh không đúng hoặc đã hết hạn. Hãy kiểm tra mã hoặc yêu cầu mã mới.';
    if (error.message === 'admin_required') return 'Chỉ quản trị viên đang hoạt động mới có thể đặt lại mật khẩu tại đây.';
    if (error.status === 429) return 'Quá nhiều yêu cầu. Vui lòng chờ ít phút rồi thử lại.';
    if (error.code === 'weak_password') return 'Mật khẩu quá yếu. Hãy dùng mật khẩu dài hơn, gồm chữ, số và ký tự đặc biệt.';
    if (error.code === 'same_password') return 'Mật khẩu mới phải khác mật khẩu hiện tại.';
    if (error.code === 'invalid_credentials') return 'Mật khẩu hiện tại không đúng.';
    if (error.code === 'reauthentication_needed') return 'Vui lòng đăng nhập lại trước khi đổi mật khẩu.';
    if (error.status === 401 || error.status === 403 || error.message === 'expired') return 'Phiên đã hết hạn. Hãy đăng nhập lại hoặc yêu cầu mã mới.';
    return 'Không thể hoàn tất yêu cầu. Hãy kiểm tra kết nối và thử lại.';
}
$('forgot').onclick = () => {
    const email = $('auth').elements.email.value;
    showAuth('requestReset');
    $('requestReset').elements.email.value = email;
    $('requestReset').elements.email.focus();
};
for (const back of document.querySelectorAll('.back')) back.onclick = () => {
    if (!$('reset').hidden) api.logout();
    showAuth('auth');
    $('auth').elements.email.focus();
};
$('requestReset').onsubmit = async event => {
    event.preventDefault();
    const form = event.currentTarget;
    if (form.getAttribute('aria-busy') === 'true') return;
    const feedback = $('requestFeedback');
    busy(form,true);
    feedback.textContent = '';
    try {
        const email = form.elements.email.value.trim();
        await api.requestReset(email);
        showReset(email,true);
    } catch (error) {
        feedback.className = 'error';
        feedback.textContent = authError(error);
    } finally { busy(form,false); }
};
$('profileButton').onclick = () => {
    $('change').elements.username.value = api.email();
    $('profile').showModal();
    $('change').elements.current.focus();
};
$('closeProfile').onclick = () => $('profile').close();
$('profile').oncancel = event => { if ($('closeProfile').disabled) event.preventDefault(); };
$('profile').onclose = () => {
    resetForm($('change'));
    $('change').elements.username.value = '';
    $('changeError').textContent = '';
};
$('change').onsubmit = $('reset').onsubmit = async event => {
    event.preventDefault();
    const form = event.currentTarget;
    if (form.getAttribute('aria-busy') === 'true') return;
    const change = form.id === 'change';
    const fields = form.elements;
    const next = fields.next.value;
    const current = fields.current?.value;
    const errorBox = $(form.id+'Error');
    errorBox.textContent = '';
    const policyError = passwordError(next);
    const needsCode = !change && !$('otpField').hidden;
    if (needsCode && !/^[0-9]{6}$/.test(fields.otp.value)) errorBox.textContent = 'Mã xác minh phải gồm đúng 6 chữ số.';
    else if (change && !current) errorBox.textContent = 'Hãy nhập mật khẩu hiện tại.';
    else if (policyError) errorBox.textContent = policyError;
    else if (next !== fields.repeat.value) errorBox.textContent = 'Mật khẩu xác nhận không khớp.';
    else if (next === current) errorBox.textContent = 'Mật khẩu mới phải khác mật khẩu hiện tại.';
    if (errorBox.textContent) return;
    busy(form,true);
    $('closeProfile').disabled = true;
    try {
        if (needsCode) {
            await api.verifyRecovery(fields.otp.value);
            // A verified code is single-use. Retry a rejected password with the same recovery session.
            fields.otp.value = '';
            stopCooldown();
            resetEmail = '';
            $('resendFeedback').textContent = '';
            $('resend').hidden = $('otpField').hidden = true;
            $('resetAccount').textContent = 'Đã xác minh email '+api.email()+'.';
        }
        await api.updatePassword(next,current);
        toast('Đã cập nhật mật khẩu thành công.');
        if (change) {
            resetForm(form);
            $('profile').close();
        } else {
            showAuth('auth');
            view = 'overview';
            await reload();
        }
    } catch (error) {
        if (error.code === 'invalid_credentials') errorBox.textContent = authError(error);
        else if (error.message === 'admin_required' || error.message === 'expired' || error.status === 401) signOut(authError(error));
        else {
            errorBox.textContent = authError(error);
            if (error.message === 'invalid_code') fields.otp.select();
        }
    } finally {
        $('closeProfile').disabled = false;
        busy(form,false);
    }
};

async function startAuth() {
    if (api.callback) {
        $('login').hidden = false;
        showAuth('reset');
        $('resetAccount').textContent = 'Đang kiểm tra liên kết…';
    }
    busy($('auth'), true);
    try {
        await api.initialize();
        if (api.callback) {
            $('login').hidden = false;
            showReset(api.email(), false);
        } else if (api.actor()) {
            view = 'overview';
            $('listingStatus').value = '';
            page = 0;
            await reload('', false); // Vào thẳng dashboard, không bao giờ hiện login
        } else {
            $('login').hidden = false; // Không có session → mới hiện login
        }
    } catch (error) {
        $('login').hidden = false;
        showAuth('auth');
        const messages = {
            config_fetch: 'Không tải được config.json. Hãy kiểm tra đường dẫn triển khai.',
            config_invalid: 'Cấu hình Supabase không hợp lệ. Hãy kiểm tra URL và khóa công khai trong config.json.',
            sdk_missing: 'Không tải được SDK Supabase. Hãy kiểm tra tệp JavaScript trong thư mục assets.',
            sdk_init: 'Không khởi tạo được Supabase Auth. Hãy kiểm tra cấu hình và phiên bản SDK.',
            invalid_link: 'Liên kết không hợp lệ hoặc đã hết hạn. Hãy chọn Quên mật khẩu để nhận mã mới.'
        };
        $('loginError').textContent = messages[error.message] || 'Không tải được cấu hình đăng nhập. Hãy kiểm tra kết nối và tải lại trang.';
    } finally {
        busy($('auth'), false);
        if (!api.ready()) {
            $('auth').querySelector('[type=submit]').disabled = true;
            $('forgot').disabled = true;
        }
    }
}
startAuth();
