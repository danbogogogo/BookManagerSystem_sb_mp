/**
 * 图书管理系统 —— 前端逻辑（原生 JS，无框架、无构建）
 *
 * 五个约定，看懂这五条就懂了整个文件：
 *   1. 所有请求都走 request()，它统一加 satoken 请求头、统一解析 {code,message,data}、
 *      统一处理 401 跳登录。业务代码里不要再直接写 fetch。
 *   2. 后端成功返回 code=200，业务错误是 code=400/401，所以判断只看 code，不看 HTTP 状态。
 *   3. 页面不用框架，靠「重新拉一遍列表 + 整块 innerHTML 重绘」保证数据和后端一致，
 *      数据量小时这样最简单、最不容易出现状态不同步。
 *   4. 「后端自检」页会真实走一遍增删改借还，跑完自动清理，用来随时定位后端坏在哪。
 *   5. 前端只做「展示控制」：谁能看到哪个按钮由 ABILITIES 表 + can() 决定；
 *      真正能不能做，永远由后端的 @SaCheckRole 说话，前端判断只是体验，不是安全边界。
 */

/* ==================== 常量 & 状态 ==================== */

const TOKEN_KEY = 'bm_token';
const USER_KEY = 'bm_userId';

const $ = (selector) => document.querySelector(selector);

const state = {
    books: [],
    users: [],
    myBooks: [],
    editingBook: null,   // null 表示新增
    editingUser: null,
    me: null,            // /myInfo 返回的当前登录用户（id、姓名、role 都在里面）
    role: 'user',        // 角色只信任后端；没拿到之前一律当最小权限 user
};

/* ==================== 权限 ==================== */

/**
 * 「入口 / 按钮 → 需要什么角色」的唯一映射表。
 * 增权限、改权限都只改这张表，不要在各个 render 函数里散落 if (role === 'admin')。
 * 键名 = HTML 里的 data-perm，值 = 允许看到它的角色列表。
 */
const ABILITIES = {
    'book.add': ['admin'],
    'book.edit': ['admin'],
    'book.delete': ['admin'],
    'user.list': ['admin'],     // 用户管理页签（后端 /user/list 也限管理员）
    'user.add': ['admin'],
    'user.edit': ['admin'],
    'user.delete': ['admin'],
    'check.run': ['admin'],     // 后端自检会调管理员接口，普通用户打开只会全红
};

const ROLE_LABELS = { admin: '管理员', user: '普通用户' };

/** 当前登录用户是否具备某个能力；表里没声明的能力 = 谁都不给（fail-closed） */
function can(action) {
    return (ABILITIES[action] || []).includes(state.role);
}

/**
 * 统一显隐：页面里凡是带 data-perm 的元素，一次性按当前角色刷新。
 * 新增按钮只要在 DOM 里声明 data-perm，不用改这里，也不用在每个 render 里手写判断。
 */
function applyPermissions() {
    document.querySelectorAll('[data-perm]').forEach((el) => {
        el.classList.toggle('hidden', !can(el.dataset.perm));
    });
}

/* ==================== 小工具 ==================== */

/** 转义 HTML，防止书名里带 < > 把页面结构搞坏 */
function esc(value) {
    if (value === null || value === undefined) return '';
    return String(value).replace(/[&<>"']/g, (ch) => ({
        '&': '&amp;',
        '<': '&lt;',
        '>': '&gt;',
        '"': '&quot;',
        "'": '&#39;',
    }[ch]));
}

let toastTimer = null;
function toast(message, isOk = false) {
    const el = $('#toast');
    el.textContent = message;
    el.className = 'toast ' + (isOk ? 'toast-ok' : 'toast-error');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
        el.className = 'toast hidden';
    }, 2600);
}

const currentUserId = () => localStorage.getItem(USER_KEY);

/* ==================== 请求层 ==================== */

/**
 * 最底层请求：只负责发出去、把响应体解析成 JSON 拿回来，不判断业务状态。
 * 自检页要验证「这里本该失败」的场景，所以必须有一层不抛异常的原始请求。
 */
async function requestRaw(path, options = {}) {
    const { method = 'GET', body, query } = options;

    const url = new URL(path, window.location.origin);
    if (query) {
        Object.keys(query).forEach((key) => {
            const value = query[key];
            if (value !== undefined && value !== null) url.searchParams.set(key, value);
        });
    }

    const headers = {};
    const token = localStorage.getItem(TOKEN_KEY);
    if (token) headers['satoken'] = token;

    let payload;
    if (body instanceof URLSearchParams) {
        headers['Content-Type'] = 'application/x-www-form-urlencoded;charset=UTF-8';
        payload = body;
    } else if (body !== undefined) {
        headers['Content-Type'] = 'application/json;charset=UTF-8';
        payload = JSON.stringify(body);
    }

    let response;
    try {
        response = await fetch(url.toString(), { method, headers, body: payload });
    } catch (e) {
        throw new Error('连不上服务器，请确认后端已启动（' + url.pathname + '）');
    }

    const text = await response.text();
    let json;
    try {
        json = text ? JSON.parse(text) : {};
    } catch (e) {
        // 正常不会走到这里；真走到了说明后端返回了非 JSON（比如模板报错页）
        throw new Error(`返回的不是 JSON（HTTP ${response.status}）：${text.slice(0, 80)}`);
    }
    return { json, status: response.status };
}

/**
 * 业务请求：在 requestRaw 之上加统一的登录态与错误处理，返回 Result 里的 data。
 * @param {string} path   例如 '/book/list'
 * @param {object} options { method, body, query }
 *   body 传对象 => 发 JSON；传 URLSearchParams => 发表单（登录接口用的是表单）
 */
async function request(path, options = {}) {
    const { json } = await requestRaw(path, options);

    // 登录过期：清掉本地登录态，退回登录页
    if (json.code === 401) {
        clearLogin();
        renderLogin();
        throw new Error(json.message || '登录已过期，请重新登录');
    }
    if (json.code !== 200) {
        throw new Error(json.message || `请求失败（code=${json.code}）`);
    }
    return json.data;
}

/* ==================== 登录态 ==================== */

function saveLogin(token, userId) {
    localStorage.setItem(TOKEN_KEY, token);
    localStorage.setItem(USER_KEY, userId);
}

function clearLogin() {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    // 角色必须跟着登录态一起清掉，否则换账号登录会短暂沿用上一个人的权限
    state.me = null;
    state.role = 'user';
}

function renderLogin() {
    $('#login-view').classList.remove('hidden');
    $('#app-view').classList.add('hidden');
    $('#login-password').value = '';
}

/** 顶栏显示「姓名（用户 ID）· 角色」，没有 /myInfo 数据时退化成只显示 ID */
function userLabel() {
    const id = currentUserId();
    if (!state.me) return id;
    const name = state.me.userName ? `${state.me.userName}（${id}）` : id;
    return `${name} · ${ROLE_LABELS[state.role] || state.role}`;
}

/**
 * 进入主界面。顺序很关键：
 * 先拿 /myInfo 确定「我是谁、我是什么角色」→ 再按角色刷一遍显隐 → 最后才渲染页签，
 * 这样普通用户不会先闪一下管理员按钮再消失。
 */
async function enterApp() {
    try {
        state.me = await request('/myInfo');
        state.role = (state.me && state.me.role) ? state.me.role : 'user';
    } catch (e) {
        state.me = null;
        state.role = 'user';
        // 401 时 request() 已经把界面退回登录页并清掉了 token，这里不用再弹提示
        if (!localStorage.getItem(TOKEN_KEY)) return;
        toast('获取当前用户信息失败：' + e.message);
    }

    applyPermissions();
    $('#current-user').textContent = '当前用户：' + userLabel();
    $('#login-view').classList.add('hidden');
    $('#app-view').classList.remove('hidden');
    switchTab('books');
}

/* ==================== 页签切换 ==================== */

const TAB_LOADERS = {
    books: { panel: '#tab-books', load: loadBooks },
    users: { panel: '#tab-users', load: loadUsers },
    mine: { panel: '#tab-mine', load: loadMine },
    checks: { panel: '#tab-checks', load: async () => renderChecks([]) },
};

/** 有权限门禁的页签：按钮藏起来只是看不见，这里再挡一次，防止控制台里直接 switchTab('users') */
const TAB_PERMS = {
    users: 'user.list',
    checks: 'check.run',
};

function switchTab(name) {
    if (TAB_PERMS[name] && !can(TAB_PERMS[name])) {
        toast('没有权限访问该页签');
        return;
    }
    document.querySelectorAll('.tab').forEach((btn) => {
        btn.classList.toggle('active', btn.dataset.tab === name);
    });
    document.querySelectorAll('.tab-panel').forEach((panel) => panel.classList.add('hidden'));
    $(TAB_LOADERS[name].panel).classList.remove('hidden');

    TAB_LOADERS[name].load().catch((e) => toast(e.message));
}

/* ==================== 图书 ==================== */

async function loadBooks() {
    state.books = await request('/book/list');
    renderBooks();
}

function renderBooks() {
    const keyword = $('#book-search').value.trim().toLowerCase();
    const me = currentUserId();

    const rows = state.books.filter((book) => {
        if (!keyword) return true;
        return String(book.name || '').toLowerCase().includes(keyword)
            || String(book.author || '').toLowerCase().includes(keyword);
    });

    const tbody = $('#book-tbody');
    if (rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="6" class="empty">暂无数据</td></tr>';
        return;
    }

    tbody.innerHTML = rows.map((book) => {
        const borrowed = book.userId !== null && book.userId !== undefined;
        let actionButton;
        if (!borrowed) {
            actionButton = `<button class="btn" data-act="borrow" data-id="${esc(book.id)}">借书</button>`;
        } else if (book.userId === me) {
            actionButton = `<button class="btn" data-act="return" data-id="${esc(book.id)}">还书</button>`;
        } else {
            actionButton = '<button class="btn" disabled>他人借阅</button>';
        }

        return `<tr>
            <td>${esc(book.name)}</td>
            <td>${esc(book.author)}</td>
            <td>${esc(book.variety)}</td>
            <td><span class="tag ${borrowed ? 'tag-out' : 'tag-in'}">${borrowed ? '已借出' : '在馆'}</span></td>
            <td>${borrowed ? esc(book.userId) : '-'}</td>
            <td class="ops">
                <button class="btn hidden" data-perm="book.edit" data-act="edit-book" data-id="${esc(book.id)}">编辑</button>
                <button class="btn btn-danger hidden" data-perm="book.delete" data-act="del-book" data-id="${esc(book.id)}">删除</button>
                ${actionButton}
            </td>
        </tr>`;
    }).join('');

    // 行内按钮是刚拼出来的，必须再刷一次权限（applyPermissions 会按 data-perm 决定显隐）
    applyPermissions();
}

function openBookDialog(book) {
    state.editingBook = book || null;
    $('#book-dialog-title').textContent = book ? '编辑图书' : '新增图书';
    $('#book-name').value = book ? (book.name || '') : '';
    $('#book-author').value = book ? (book.author || '') : '';
    $('#book-variety').value = book ? (book.variety || '') : '';
    $('#book-dialog-error').textContent = '';
    $('#book-dialog').classList.remove('hidden');
    $('#book-name').focus();
}

async function saveBook() {
    const name = $('#book-name').value.trim();
    const author = $('#book-author').value.trim();
    const variety = $('#book-variety').value.trim();
    const errorBox = $('#book-dialog-error');
    errorBox.textContent = '';

    if (!name || !author || !variety) {
        errorBox.textContent = '书名、作者、分类都不能为空';
        return;
    }

    try {
        if (state.editingBook) {
            // 注意：这里必须把原来的 borrowed / userId 一起带上。
            // 因为 Book.borrowed 是基本类型 boolean，后端 updateById 会把它一起写库，
            // 只传 name/author/variety 的话，已借出的书会被悄悄改成「在馆」。
            await request('/book', {
                method: 'PUT',
                body: { ...state.editingBook, name, author, variety },
            });
        } else {
            await request('/book', { method: 'POST', body: { name, author, variety } });
        }
        $('#book-dialog').classList.add('hidden');
        toast('保存成功', true);
        await loadBooks();
    } catch (e) {
        errorBox.textContent = e.message;
    }
}

async function deleteBook(id) {
    if (!window.confirm('确定删除这本书吗？删除后不可恢复。')) return;
    await request('/book', { method: 'DELETE', query: { id } });
    toast('已删除', true);
    await loadBooks();
}

async function borrowBook(bookId) {
    await request('/borrow', {
        method: 'POST',
        body: { userId: currentUserId(), bookId },
    });
    toast('借阅成功', true);
    await loadBooks();
}

async function returnBook(bookId) {
    await request('/borrow/return', {
        method: 'POST',
        body: { userId: currentUserId(), bookId },
    });
    toast('归还成功', true);
    await loadBooks();
}

/* ==================== 用户 ==================== */

async function loadUsers() {
    state.users = await request('/user/list');
    renderUsers();
}

function renderUsers() {
    const keyword = $('#user-search').value.trim().toLowerCase();

    const rows = state.users.filter((user) => {
        if (!keyword) return true;
        return String(user.userName || '').toLowerCase().includes(keyword)
            || String(user.phoneNum || '').includes(keyword);
    });

    const tbody = $('#user-tbody');
    const me = currentUserId();
    if (rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="6" class="empty">暂无数据</td></tr>';
        return;
    }

    tbody.innerHTML = rows.map((user) => {
        // 「上下文不满足」和「没有能力」是两回事：管理员能删人，但不能删自己，所以这里是禁用而不是隐藏
        const isSelf = user.userId === me;
        const selfTip = isSelf ? ' disabled title="不能删除当前登录账号"' : '';
        return `<tr>
        <td>${esc(user.userId)}</td>
        <td>${esc(user.userName)}</td>
        <td>${esc(user.phoneNum)}</td>
        <td>${esc(user.age === null || user.age === undefined ? '-' : user.age)}</td>
        <td>${esc(user.borrowNum === null || user.borrowNum === undefined ? 0 : user.borrowNum)}</td>
        <td class="ops">
            <button class="btn hidden" data-perm="user.edit" data-act="edit-user" data-id="${esc(user.userId)}">编辑</button>
            <button class="btn btn-danger hidden" data-perm="user.delete" data-act="del-user" data-id="${esc(user.userId)}"${selfTip}>删除</button>
        </td>
    </tr>`;
    }).join('');

    applyPermissions();
}

function openUserDialog(user) {
    state.editingUser = user || null;
    $('#user-dialog-title').textContent = user ? '编辑用户' : '新增用户';
    $('#user-name').value = user ? (user.userName || '') : '';
    $('#user-phone').value = user ? (user.phoneNum || '') : '';
    $('#user-password').value = '';
    // 编辑时不改密码，直接隐藏这个输入框（后端 User.password 是 WRITE_ONLY，查询本来也不返回）
    $('#user-password-row').classList.toggle('hidden', Boolean(user));
    $('#user-dialog-error').textContent = '';
    $('#user-dialog').classList.remove('hidden');
    $('#user-name').focus();
}

async function saveUser() {
    const userName = $('#user-name').value.trim();
    const phoneNum = $('#user-phone').value.trim();
    const password = $('#user-password').value;
    const errorBox = $('#user-dialog-error');
    errorBox.textContent = '';

    if (!userName) { errorBox.textContent = '姓名不能为空'; return; }
    if (!/^\d{11}$/.test(phoneNum)) { errorBox.textContent = '手机号必须是 11 位数字'; return; }

    try {
        if (state.editingUser) {
            await request('/user', {
                method: 'PUT',
                body: { ...state.editingUser, userName, phoneNum },
            });
        } else {
            if (password.length < 6 || password.length > 32) {
                errorBox.textContent = '密码长度必须在 6 到 32 位之间';
                return;
            }
            await request('/user', {
                method: 'POST',
                body: { userName, phoneNum, password, borrowNum: 0 },
            });
        }
        $('#user-dialog').classList.add('hidden');
        toast('保存成功', true);
        await loadUsers();
    } catch (e) {
        errorBox.textContent = e.message;
    }
}

async function deleteUser(userId) {
    if (userId === currentUserId()) {
        toast('不能删除当前登录的账号');
        return;
    }
    if (!window.confirm(`确定删除用户 ${userId} 吗？`)) return;
    await request('/user', { method: 'DELETE', query: { id: userId } });
    toast('已删除', true);
    await loadUsers();
}

/* ==================== 我的借阅 ==================== */

async function loadMine() {
    state.myBooks = await request('/borrow/user/' + encodeURIComponent(currentUserId()));
    renderMine();
}

function renderMine() {
    const tbody = $('#mine-tbody');
    if (state.myBooks.length === 0) {
        tbody.innerHTML = '<tr><td colspan="4" class="empty">当前没有借阅中的图书</td></tr>';
        return;
    }
    tbody.innerHTML = state.myBooks.map((book) => `<tr>
        <td>${esc(book.name)}</td>
        <td>${esc(book.author)}</td>
        <td>${esc(book.variety)}</td>
        <td class="ops">
            <button class="btn" data-act="return-mine" data-id="${esc(book.id)}">还书</button>
        </td>
    </tr>`).join('');
}

/* ==================== 后端自检 ==================== */

function renderChecks(rows) {
    const tbody = $('#check-tbody');
    if (!rows || rows.length === 0) {
        tbody.innerHTML = '<tr><td colspan="3" class="empty">还没开始自检</td></tr>';
        return;
    }
    tbody.innerHTML = rows.map((row) => {
        let label;
        if (row.ok === true) label = '<span class="tag tag-pass">通过</span>';
        else if (row.ok === false) label = '<span class="tag tag-fail">失败</span>';
        else label = '<span class="tag">跳过</span>';
        return `<tr><td>${esc(row.name)}</td><td>${label}</td><td>${esc(row.detail)}</td></tr>`;
    }).join('');
}

/**
 * 一键体检：按真实业务流程把接口走一遍，哪一步断了就有一行变红，说明里是后端返回的原话。
 * 会临时新增一本书，跑完自动删掉；借还流程也会真实走一遍并还原，不会留下脏数据。
 */
async function runSelfCheck() {
    const rows = [];
    const me = currentUserId();
    let bookId = null;
    let bookName = null;

    const paint = () => renderChecks(rows);
    const record = (name, ok, detail) => {
        rows.push({ name, ok, detail });
        paint();
    };
    const run = async (name, fn) => {
        try {
            const detail = await fn();
            record(name, true, detail || '通过');
        } catch (e) {
            record(name, false, e && e.message ? e.message : String(e));
        }
    };

    $('#check-summary').textContent = '自检中…';
    $('#check-btn').disabled = true;
    paint();

    // 1. 静态页面：这一项失败说明 Sa-Token 白名单没配对，前端根本加载不出来
    await run('静态页面可访问（GET /）', async () => {
        const res = await fetch('/', { cache: 'no-store' });
        if (!res.ok) throw new Error('HTTP ' + res.status);
        const type = res.headers.get('content-type') || '';
        if (!type.includes('text/html')) {
            throw new Error('返回的不是 HTML（' + type + '），多半被 Sa-Token 拦截器拦了');
        }
        return 'HTTP 200 text/html';
    });

    await run('登录态有效（GET /myInfo）', async () => {
        const data = await request('/myInfo');
        if (!data || data.userId !== me) throw new Error('返回的账号不是当前登录账号');
        return 'userId=' + data.userId;
    });

    await run('图书列表（GET /book/list）', async () => {
        const data = await request('/book/list');
        if (!Array.isArray(data)) throw new Error('返回的不是数组');
        return '共 ' + data.length + ' 本';
    });

    await run('用户列表（GET /user/list）', async () => {
        const data = await request('/user/list');
        if (!Array.isArray(data)) throw new Error('返回的不是数组');
        return '共 ' + data.length + ' 个用户';
    });

    await run('新增图书（POST /book）', async () => {
        bookName = '自检临时书-' + Date.now();
        bookId = await request('/book', {
            method: 'POST',
            body: { name: bookName, author: '自检', variety: '自检' },
        });
        if (!bookId) throw new Error('接口没返回新书 id，后续操作都没法继续');
        return 'id=' + bookId;
    });

    if (!bookId) {
        record('查 / 改 / 借 / 还 / 删', null, '跳过：上一步没拿到新书 id');
    } else {
        await run('按 ID 查书（GET /book/{id}）', async () => {
            const book = await request('/book/' + encodeURIComponent(bookId));
            if (book.name !== bookName) throw new Error('书名不一致：' + book.name);
            return '书名一致';
        });

        await run('修改图书（PUT /book）', async () => {
            const book = await request('/book/' + encodeURIComponent(bookId));
            const newName = bookName + '-已改';
            await request('/book', { method: 'PUT', body: { ...book, name: newName } });
            const after = await request('/book/' + encodeURIComponent(bookId));
            if (after.name !== newName) throw new Error('改完还是旧值：' + after.name);
            bookName = newName;
            return '字段已更新';
        });

        await run('借书（POST /borrow）', async () => {
            await request('/borrow', { method: 'POST', body: { userId: me, bookId } });
            const list = await request('/borrow/user/' + encodeURIComponent(me));
            if (!list.some((b) => b.id === bookId)) throw new Error('借完在「我的借阅」里查不到');
            return '借阅记录已生成';
        });

        await run('重复借书应被拒绝', async () => {
            const { json } = await requestRaw('/borrow', { method: 'POST', body: { userId: me, bookId } });
            if (json.code === 200) throw new Error('同一本书被重复借出，状态校验有问题');
            if (json.code !== 400) throw new Error('期望 code=400，实际 code=' + json.code);
            return '已拒绝：' + json.message;
        });

        await run('还书（POST /borrow/return）', async () => {
            await request('/borrow/return', { method: 'POST', body: { userId: me, bookId } });
            const list = await request('/borrow/user/' + encodeURIComponent(me));
            if (list.some((b) => b.id === bookId)) throw new Error('已经归还，但「我的借阅」里还在');
            return '已归还';
        });

        await run('删除图书（DELETE /book）', async () => {
            await request('/book', { method: 'DELETE', query: { id: bookId } });
            const { json } = await requestRaw('/book/' + encodeURIComponent(bookId));
            if (json.code === 200) throw new Error('删完还能查到');
            bookId = null;
            return '已删除且确认查不到';
        });
    }

    await run('查不存在的图书应报错（GET /book/1）', async () => {
        const { json } = await requestRaw('/book/1');
        if (json.code === 200) throw new Error('查不存在的书竟然成功了');
        if (json.code !== 400) throw new Error('期望 code=400，实际 code=' + json.code);
        return '已返回：' + json.message;
    });

    // 兜底清理：中途失败时把临时书删掉，别污染列表
    if (bookId) {
        try {
            await request('/book', { method: 'DELETE', query: { id: bookId } });
            record('清理临时数据', true, '已删除临时图书');
        } catch (e) {
            record('清理临时数据', false, '删除失败，请手动删掉「' + bookName + '」');
        }
    }

    const failed = rows.filter((r) => r.ok === false).length;
    const passed = rows.filter((r) => r.ok === true).length;
    $('#check-summary').textContent = failed === 0
        ? `全部通过（${passed} 项）`
        : `${failed} 项失败 / ${passed} 项通过 —— 从第一条红的开始修`;
    $('#check-btn').disabled = false;

    await loadBooks().catch(() => {});
}

/** 登录页的小体检：登录进不去时，先用它判断是后端没起来、拦截器配错、还是接口不存在 */
async function runQuickCheck() {
    const box = $('#login-check');
    box.textContent = '检测中…';
    const lines = [];

    try {
        const { json } = await requestRaw('/book/list');
        lines.push(json.code === 401
            ? '✅ 接口已拦截：未登录访问 /book/list 返回 code=401'
            : '⚠️ 未登录访问 /book/list 返回 code=' + json.code + '，检查 SaTokenConfig 白名单');
    } catch (e) {
        lines.push('❌ 连不上后端：' + e.message);
    }

    try {
        const { json } = await requestRaw('/doLogin', {
            method: 'POST',
            body: new URLSearchParams({ userId: '', password: '' }),
        });
        lines.push(json.code === 400 || json.code === 200
            ? '✅ /doLogin 接口存在（code=' + json.code + '）'
            : '❌ /doLogin 返回 code=' + json.code + '：' + json.message);
    } catch (e) {
        lines.push('❌ 登录接口不可用：' + e.message);
    }

    box.textContent = lines.join('\n');
}

/* ==================== 事件绑定 ==================== */

function findBook(id) {
    return state.books.find((book) => book.id === id);
}

function findUser(id) {
    return state.users.find((user) => user.userId === id);
}

async function handleLogin(event) {
    event.preventDefault();
    const userId = $('#login-userId').value.trim();
    const password = $('#login-password').value;
    const errorBox = $('#login-error');
    errorBox.textContent = '';

    if (!userId || !password) {
        errorBox.textContent = '请输入用户 ID 和密码';
        return;
    }

    try {
        const token = await request('/doLogin', {
            method: 'POST',
            body: new URLSearchParams({ userId, password }),
        });
        saveLogin(token, userId);
        await enterApp();
    } catch (e) {
        errorBox.textContent = e.message;
    }
}

async function handleLogout() {
    try {
        await request('/logout', { method: 'POST' });
    } catch (e) {
        // 退出失败不影响本地清理，token 过期本来就该退出去
    }
    clearLogin();
    renderLogin();
}

async function onBookTableClick(event) {
    const button = event.target.closest('button[data-act]');
    if (!button) return;
    const id = button.dataset.id;

    try {
        switch (button.dataset.act) {
            case 'edit-book': {
                const book = findBook(id);
                if (book) openBookDialog(book);
                break;
            }
            case 'del-book':
                await deleteBook(id);
                break;
            case 'borrow':
                await borrowBook(id);
                break;
            case 'return':
                await returnBook(id);
                break;
        }
    } catch (e) {
        toast(e.message);
    }
}

async function onUserTableClick(event) {
    const button = event.target.closest('button[data-act]');
    if (!button) return;
    const id = button.dataset.id;

    try {
        switch (button.dataset.act) {
            case 'edit-user': {
                const user = findUser(id);
                if (user) openUserDialog(user);
                break;
            }
            case 'del-user':
                await deleteUser(id);
                break;
        }
    } catch (e) {
        toast(e.message);
    }
}

async function onMineTableClick(event) {
    const button = event.target.closest('button[data-act]');
    if (!button) return;
    if (button.dataset.act !== 'return-mine') return;

    try {
        await request('/borrow/return', {
            method: 'POST',
            body: { userId: currentUserId(), bookId: button.dataset.id },
        });
        toast('归还成功', true);
        await loadMine();
    } catch (e) {
        toast(e.message);
    }
}

function bindEvents() {
    $('#login-form').addEventListener('submit', handleLogin);
    $('#logout-btn').addEventListener('click', handleLogout);
    $('#login-check-btn').addEventListener('click', runQuickCheck);
    $('#check-btn').addEventListener('click', runSelfCheck);

    document.querySelectorAll('.tab').forEach((btn) => {
        btn.addEventListener('click', () => switchTab(btn.dataset.tab));
    });

    $('#book-search').addEventListener('input', renderBooks);
    $('#user-search').addEventListener('input', renderUsers);

    $('#book-add-btn').addEventListener('click', () => openBookDialog(null));
    $('#user-add-btn').addEventListener('click', () => openUserDialog(null));

    $('#book-refresh').addEventListener('click', () => switchTab('books'));
    $('#user-refresh').addEventListener('click', () => switchTab('users'));
    $('#mine-refresh').addEventListener('click', () => switchTab('mine'));

    $('#book-save').addEventListener('click', saveBook);
    $('#user-save').addEventListener('click', saveUser);

    $('#book-cancel').addEventListener('click', () => $('#book-dialog').classList.add('hidden'));
    $('#user-cancel').addEventListener('click', () => $('#user-dialog').classList.add('hidden'));

    $('#book-tbody').addEventListener('click', onBookTableClick);
    $('#user-tbody').addEventListener('click', onUserTableClick);
    $('#mine-tbody').addEventListener('click', onMineTableClick);

    // 弹窗里按回车 = 保存
    ['#book-name', '#book-author', '#book-variety'].forEach((selector) => {
        $(selector).addEventListener('keydown', (e) => {
            if (e.key === 'Enter') { e.preventDefault(); saveBook(); }
        });
    });
    ['#user-name', '#user-phone', '#user-password'].forEach((selector) => {
        $(selector).addEventListener('keydown', (e) => {
            if (e.key === 'Enter') { e.preventDefault(); saveUser(); }
        });
    });
}

/* ==================== 启动 ==================== */

document.addEventListener('DOMContentLoaded', () => {
    bindEvents();
    renderChecks([]);
    // 本地还留着 token 就直接进主界面（token 可能已过期，第一次请求返回 401 会自动退回登录页）
    if (localStorage.getItem(TOKEN_KEY)) {
        enterApp();
    } else {
        renderLogin();
    }
});
