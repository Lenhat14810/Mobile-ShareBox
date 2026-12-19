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
let epoch = 0, loading = false;
function el(tag, text, style) {
    const node = document.createElement(tag);
    if (text != null) node.textContent = text;
    if (style) node.className = style;
    return node;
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
    for (const id of ['zoom','confirm','detail','moderate']) $(id).close();
    selected = null;
    cases = [];
    users = products = candidate = null;
    profileIdentity();
    writable = false;
    release(ids.table);
    release(ids.detail);
    for (const id of ['rows','stats','summary','decisionNote','notice','deposit','badge','message','result']) $(id).replaceChildren();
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
async function reload(success='', entering=false) {
    const request = ++epoch;
    loading = $('refresh').disabled = $('applyListing').disabled = true;
    $('message').textContent = 'Đang tải hồ sơ…';
    try {
        const [result, people, listings] = await Promise.all([api.listCases(),
            ...[api.listUsers,api.listProducts].map(fetchList => fetchList().catch(error => {
                if ([401,403].includes(error.status) || error.message === 'expired') throw error;
                return null;
            }))]);
        if (request !== epoch) return;
        const logged = !entering || await api.recordLogin();
        if (request !== epoch) return;
        users = people;
        profileIdentity();
        products = listings;
        loading = false;
        cases = result.items;
        writable = result.writable;
        $('message').textContent = writable ? success || 'Cập nhật lúc ' + date(Date.now()) :
            'Chế độ chỉ đọc. Cần cài đặt admin_setup.sql để xử lý và xem đầy đủ hồ sơ.';
        if (!users || !products) $('message').textContent += ' · Thiếu dữ liệu quản trị. Kiểm tra kết nối và admin_users_products.sql.';
        if (!logged) $('message').textContent += ' · Không ghi được nhật ký đăng nhập. Kiểm tra kết nối và cấu hình nhật ký.';
        $('login').hidden = true;
        $('dashboard').hidden = false;
        render();
    } catch (error) {
        if (request !== epoch) return;
        writable = false;
        if ($('dashboard').hidden || error.status === 403) signOut(errorText(error));
        else {
            products = users = null;
            displayError(error,'message');
            render();
        }
    } finally { loading = $('refresh').disabled = $('applyListing').disabled = false; }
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
$('refresh').onclick = () => view==='activity' ? loadActivity() : reload();
const listingLabels = {PUBLISHED:'Đang hiển thị',HIDDEN:'Đã ẩn',DRAFT:'Bản nháp',DELETED:'Đã gỡ'};
const activityLabels = {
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
async function loadActivity() {
    const id = ++logRequest;
    activities = null;
    logMessage = 'Đang tải nhật ký…';
    render();
    try {
        const rows = await api.activityLog();
        if (id !== logRequest) return;
        activities = rows;
        logMessage = 'Chưa có hoạt động.';
    } catch (error) {
        if (id !== logRequest) return;
        if ([401,403].includes(error.status) || error.message==='expired') {
            signOut(errorText(error));
            return;
        }
        logMessage = error.code === 'PGRST202' ? 'Chưa có RPC nhật ký. Hãy kiểm tra admin_activity_log.sql.' :
            'Không tải được nhật ký. Hãy chọn Làm mới để thử lại.';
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
    const detail = el('div',[item.title,states[item.state]].filter(Boolean).join(' · '));
    if (item.kind === 'LOGIN' || item.kind === 'LOGOUT') detail.textContent = 'ShareBox Web Admin';
    else detail.append(el('small',ref+' #'+item.ref));
    const kind = el('b',activityLabels[item.kind] || 'Khác','pill kind '+item.kind);
    for (const value of [stamp,actor,kind,detail]) {
        const cell = el('td');
        cell.append(value);
        row.append(cell);
    }
    $('rows').append(row);
}

const titles = {overview:'Tổng quan',cases:'Xử lý tranh chấp',users:'Người dùng',products:'Sản phẩm',activity:'Nhật ký hoạt động'};
let view = 'overview', users = null, products = null, candidate = null;
function tab(next, status='') {
    view = next;
    logRequest++;
    activities = null;
    $('activityType').value = '';
    page = 0;
    $('search').value = $('listingStatus').value = '';
    $('status').value = status;
    if (view==='activity') loadActivity();
    else render();
    $('title').focus();
}
for (const key of Object.keys(titles)) $(key+'Tab').onclick = () => tab(key);
$('all').onclick = () => tab('cases');
$('activityType').onchange = $('search').oninput = $('listingStatus').onchange = $('status').onchange = () => { page=0; render(); };

function listingAction(item) {
    if (item.status !== 'PUBLISHED' && !(item.status === 'HIDDEN' && item.can_restore))
        return el('small',item.status === 'HIDDEN' ? 'Không thể hiện lại' : '—');
    const hide = item.status === 'PUBLISHED';
    const button = el('button',hide ? 'Ẩn tin' : 'Hiện lại','toggle'+(hide?' danger':''));
    button.disabled = loading;
    button.onclick = () => {
        if (saving || loading) return;
        candidate = item;
        $('moderateTitle').textContent = hide ? 'Ẩn tin đăng?' : 'Hiện lại tin đăng?';
        $('listingInfo').textContent = '“'+item.title+'” · '+(item.owner_name || 'Chủ đồ')+
            (hide ? ' sẽ bị ẩn khỏi danh mục.' : ' sẽ xuất hiện lại trong danh mục.');
        $('moderate').showModal();
    };
    return button;
}
$('cancelListing').onclick = () => $('moderate').close();
$('moderate').oncancel = e => { if (saving) e.preventDefault(); };
$('moderate').onclose = () => { candidate = null; $('listingInfo').textContent = ''; };
$('applyListing').onclick = async () => {
    if (saving || !candidate) return;
    saving = $('applyListing').disabled = $('cancelListing').disabled = true;
    const next = candidate.status === 'PUBLISHED' ? 'HIDDEN' : 'PUBLISHED';
    let message;
    try {
        await api.setVisibility(candidate,next);
        message = next === 'HIDDEN' ? 'Đã ẩn tin.' : 'Đã hiện lại tin.';
    } catch (error) {
        if (error.status === 401 || error.status === 403 || error.message === 'expired') {
            signOut(errorText(error));
            return;
        }
        message = error.status === 409 ? 'Tin đã thay đổi. Hãy kiểm tra lại.' :
            error.code === 'PGRST202' ? 'Chưa cài RPC ẩn và hiện tin.' : 'Không xác nhận được kết quả. Hãy kiểm tra lại tin.';
    } finally {
        $('moderate').close();
        saving = $('applyListing').disabled = $('cancelListing').disabled = false;
    }
    await reload(message);
};

function directoryRow(item, isUser) {
    const row = el('tr');
    const title = isUser ? item.display_name || 'Người dùng ShareBox' : item.title;
    const thumb = el('div',isUser ? title.trim().slice(0,1).toUpperCase() : '—',isUser?'thumb avatar':'thumb');
    const identity = el('div',null,'product');
    identity.append(thumb,el('strong',title));
    identity.title = item.id;
    const cells = isUser ?
        [identity,item.email,item.phone,el('b',item.is_admin?'Admin':'User',item.is_admin?'pill admin':'pill'),date(item.created_at)] :
        [identity,money(item.price),item.owner_name,el('b',listingLabels[item.status],'pill '+item.status),date(item.created_at),listingAction(item)];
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
    const overview = view === 'overview', isUser = view === 'users', isProduct = view === 'products';
    const log = view === 'activity';
    const directory = isUser || isProduct || log;
    $('activityHead').hidden = $('activityHint').hidden = $('activityType').hidden = !log;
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
    const hint = log ? 'Tìm tên hoặc email quản trị viên…' : isUser ? 'Tìm tên, email, số điện thoại…' : isProduct ? 'Tìm sản phẩm, chủ đồ…' : 'Tìm mã, tên, sản phẩm, lý do…';
    $('search').placeholder = hint;
    $('search').setAttribute('aria-label',hint);
    $('badge').textContent = cases.filter(pending).length;
    $('stats').replaceChildren();
    function stat(label,count,go) {
        const card = el('button',label);
        card.append(el('strong',count ?? '—'));
        card.onclick = go;
        $('stats').append(card);
    }
    stat('Tổng người dùng',users?.length,()=>tab('users'));
    stat('Tổng sản phẩm',products?.length,()=>tab('products'));
    for (const [key,label] of Object.entries(labels))
        stat(label,cases.filter(d=>d.status===key).length,()=>tab('cases',key));
    const query = fold($('search').value.trim());
    const status = $(isProduct ? 'listingStatus' : 'status').value;
    const data = log ? activities : isUser ? users : isProduct ? products : cases;
    const filtered = (data || []).filter(d => {
        if (overview) return pending(d);
        if (log) return (!$('activityType').value || $('activityType').value===d.kind)
            && fold([d.actor_name || 'Không xác định',d.actor_email].join(' ')).includes(query);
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
        showAuth('reset');
        $('resetAccount').textContent = 'Đang kiểm tra liên kết…';
    }
    busy($('auth'),true);
    try {
        await api.initialize();
        if (api.callback) {
            showReset(api.email(),false);
        }
    } catch (error) {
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
        busy($('auth'),false);
        if (!api.ready()) {
            $('auth').querySelector('[type=submit]').disabled = true;
            $('forgot').disabled = true;
        }
    }
}
startAuth();
