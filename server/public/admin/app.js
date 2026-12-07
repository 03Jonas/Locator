import {
  api,
  getToken,
  setToken,
  clearToken,
  downloadCsv,
  downloadText,
  ApiError
} from './api.js';

/* ---------------------------------------------------------------- 工具 */

const $ = (sel, root = document) => root.querySelector(sel);
const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

const ICONS = {
  grid: '<rect x="3" y="3" width="7" height="7" rx="2"/><rect x="14" y="3" width="7" height="7" rx="2"/><rect x="3" y="14" width="7" height="7" rx="2"/><rect x="14" y="14" width="7" height="7" rx="2"/>',
  key: '<circle cx="8" cy="12" r="4"/><path d="M12 12h9M17 12v3M20 12v2"/>',
  box: '<path d="M21 8l-9-5-9 5v8l9 5 9-5z"/><path d="M3 8l9 5 9-5M12 13v8"/>',
  list: '<path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"/>',
  refresh: '<path d="M21 12a9 9 0 1 1-3-6.7"/><path d="M21 4v5h-5"/>',
  copy: '<rect x="9" y="9" width="11" height="11" rx="2"/><path d="M5 15V5a2 2 0 0 1 2-2h8"/>',
  edit: '<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z"/>',
  power: '<path d="M12 3v9"/><path d="M6.5 6.5a8 8 0 1 0 11 0"/>',
  trash: '<path d="M3 6h18M8 6V4h8v2M19 6l-1 14H6L5 6"/><path d="M10 11v5M14 11v5"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  download: '<path d="M12 3v12M7 10l5 5 5-5"/><path d="M4 21h16"/>',
  left: '<path d="M15 18l-6-6 6-6"/>',
  right: '<path d="M9 18l6-6-6-6"/>',
  x: '<path d="M18 6L6 18M6 6l12 12"/>',
  up: '<path d="M12 19V5M6 11l6-6 6 6"/>',
  down: '<path d="M12 5v14M6 13l6 6 6-6"/>',
  unlock: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 7.5-2"/>',
  shield: '<path d="M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6z"/><path d="M9 12l2 2 4-4"/>',
  alert: '<circle cx="12" cy="12" r="9"/><path d="M12 8v5M12 17h.01"/>'
};

function icon(name, size = 18) {
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${ICONS[name] || ''}</svg>`;
}

function esc(v) {
  return String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

const nf = new Intl.NumberFormat('zh-CN');
const num = (v) => nf.format(Number(v) || 0);
const money = (v) =>
  (Number(v) || 0).toLocaleString('zh-CN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function pad(n) {
  return String(n).padStart(2, '0');
}

function fmtDate(ts) {
  if (!ts) return '—';
  const d = new Date(ts);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

function fmtDateTime(ts) {
  if (!ts) return '—';
  const d = new Date(ts);
  return `${fmtDate(ts)} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function toLocalInput(ts) {
  const d = new Date(ts);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
}

function daysLeft(ts) {
  const diff = ts - Date.now();
  if (diff <= 0) return '已过期';
  const d = Math.ceil(diff / 86400000);
  return d <= 0 ? '今天到期' : `剩 ${d} 天`;
}

function shortId(id) {
  const s = String(id || '');
  return s.length > 16 ? `${s.slice(0, 8)}…${s.slice(-4)}` : s;
}

/**
 * 取表单字段。
 * 不能写 form.name / form.id —— 表单内若有同名控件，具名访问会覆盖内置属性，
 * 拿到的是输入框而不是字符串。统一走 elements.namedItem。
 */
function field(form, name) {
  return form.elements.namedItem(name);
}

let toastTimer = null;
function toast(msg, isError = false) {
  const el = $('#toast');
  el.textContent = msg;
  el.className = `toast show${isError ? ' err' : ''}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    el.className = `toast${isError ? ' err' : ''}`;
  }, 2400);
}

let copyFallback = null;
async function copyText(text) {
  try {
    await navigator.clipboard.writeText(text);
    toast('已复制到剪贴板');
  } catch {
    const ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.opacity = '0';
    document.body.appendChild(ta);
    ta.select();
    document.execCommand('copy');
    ta.remove();
    toast('已复制到剪贴板');
  }
}

/* ---------------------------------------------------------------- 状态 */

const state = {
  view: 'dashboard',
  me: null,
  plans: [],
  batches: [],
  list: null,
  selected: new Set(),
  stats: null,
  filters: { q: '', planId: '', status: '', batchId: '', page: 1, size: 20 },
  lastGen: null,
  renderSeq: 0
};

const STATUS = {
  unused: ['未使用', 'unused'],
  active: ['使用中', 'active'],
  exhausted: ['已用尽', 'exhausted'],
  expired: ['已过期', 'expired'],
  disabled: ['已禁用', 'disabled']
};

function statusChip(s) {
  const [label, cls] = STATUS[s] || [s, 'exhausted'];
  return `<span class="chip ${cls}">${label}</span>`;
}

function actionTone(action) {
  const a = String(action || '');
  if (/删除/.test(a)) return 'red';
  if (/创建|生成|解绑/.test(a)) return 'green';
  if (/修改|调整|导出/.test(a)) return 'amber';
  return 'brand';
}

/* ---------------------------------------------------------------- 登录 */

function showLogin(message = '') {
  $('#app').classList.add('hidden');
  $('#login').classList.remove('hidden');
  const err = $('#loginError');
  if (message) {
    err.textContent = message;
    err.classList.remove('hidden');
  } else {
    err.classList.add('hidden');
    err.textContent = '';
  }
  setTimeout(() => $('#password')?.focus(), 60);
}

function showApp() {
  $('#login').classList.add('hidden');
  $('#app').classList.remove('hidden');
}

async function handleLogin(e) {
  e.preventDefault();
  const btn = $('#loginBtn');
  const pwd = $('#password').value.trim();
  if (!pwd) return;
  btn.disabled = true;
  btn.textContent = '登录中…';
  try {
    const data = await api('/login', { method: 'POST', body: { password: pwd } });
    setToken(data.token);
    state.me = { usingDefaultPassword: data.usingDefaultPassword };
    $('#password').value = '';
    showApp();
    if (!location.hash) location.hash = '#/dashboard';
    setView(hashView());
    checkHealth();
  } catch (err) {
    $('#loginError').textContent = err.message || '登录失败';
    $('#loginError').classList.remove('hidden');
    $('#password').select();
  } finally {
    btn.disabled = false;
    btn.textContent = '登 录';
  }
}

/* ---------------------------------------------------------------- 路由 */

const META = {
  dashboard: ['概览', '卡密与授权状态一览'],
  codes: ['卡密管理', '生成、筛选、解绑与删除'],
  plans: ['套餐配置', '改价改次数即时生效，客户端无需发版'],
  logs: ['操作日志', '谁在什么时候改了什么'],
  releases: ['版本发布', '上传安装包，客户端从服务器下载']
};

function hashView() {
  const raw = (location.hash || '#/dashboard').replace(/^#\/?/, '').split('?')[0];
  return META[raw] ? raw : 'dashboard';
}

function setView(name) {
  state.view = name;
  const [title, sub] = META[name] || META.dashboard;
  $('#pageTitle').textContent = title;
  $('#pageSub').textContent = sub;
  $$('.nav-item').forEach((a) => a.classList.toggle('active', a.dataset.nav === name));

  if (name === 'dashboard') return renderDashboard();
  if (name === 'codes') return renderCodes();
  if (name === 'plans') return renderPlans();
  if (name === 'logs') return renderLogs();
  if (name === 'releases') return renderReleases();
  return renderDashboard();
}

function skeleton() {
  return '<div class="skeleton"></div>';
}

function errorBox(message) {
  return `<div class="card" style="padding:44px 20px;text-align:center">
    <div class="empty" style="padding:0">
      <div class="empty-ico">${icon('alert', 22)}</div>
      <p>${esc(message)}</p>
      <div style="margin-top:14px"><button class="btn sm" data-action="refresh">重新加载</button></div>
    </div>
  </div>`;
}

async function loadPlans(force = false) {
  if (state.plans.length && !force) return state.plans;
  const data = await api('/plans');
  state.plans = data.plans;
  return state.plans;
}

/* ---------------------------------------------------------------- 概览 */

async function renderDashboard() {
  const view = $('#view');
  const seq = ++state.renderSeq;
  view.innerHTML = skeleton();
  try {
    const [stats, audit] = await Promise.all([api('/stats'), api('/audit?limit=6')]);
    if (seq !== state.renderSeq) return;
    state.stats = stats;
    view.innerHTML = dashboardHtml(stats, audit.items);
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    view.innerHTML = errorBox(err.message);
  }
}

function dashboardHtml(s, logs) {
  const t = s.totals;
  const maxDay = Math.max(1, ...s.trend.flatMap((d) => [d.activate, d.consume]));
  const hasTrend = s.trend.some((d) => d.activate || d.consume);
  const maxCodes = Math.max(1, ...s.plans.map((p) => p.codes));

  const trendBars = s.trend
    .map((d) => {
      const ah = d.activate ? Math.max(3, Math.round((d.activate / maxDay) * 112)) : 3;
      const ch = d.consume ? Math.max(3, Math.round((d.consume / maxDay) * 112)) : 3;
      return `<div class="chart-col" title="${d.date} 激活 ${d.activate} · 核销 ${d.consume}">
        <div class="bars">
          <div class="bar act ${d.activate ? '' : 'zero'}" style="height:${ah}px"></div>
          <div class="bar con ${d.consume ? '' : 'zero'}" style="height:${ch}px"></div>
        </div>
        <div class="chart-x">${d.date}</div>
      </div>`;
    })
    .join('');

  const distRows = s.plans
    .filter((p) => p.codes > 0)
    .map(
      (p) => `<div class="dist-row">
        <div class="dist-top">
          <span class="dist-name">${esc(p.name)}${p.active === false ? ' <span class="muted">（停用）</span>' : ''}</span>
          <span class="dist-num">${num(p.codes)} 张</span>
        </div>
        <div class="dist-bar"><span style="width:${Math.max(2, Math.round((p.codes / maxCodes) * 100))}%"></span></div>
        <div class="dist-sub">未使用 ${num(p.unused)} · 已激活 ${num(p.activated)} · 累计核销 ${num(p.usedTimes)} 次</div>
      </div>`
    )
    .join('');

  const logRows = logs.length
    ? logs
        .map(
          (l) => `<div class="mini-row">
            <div class="grow">
              <div class="mini-title">${esc(l.action)} <span class="muted mono" style="font-size:11px">${esc(l.target)}</span></div>
              <div class="mini-sub">${esc(l.detail || '—')}</div>
            </div>
            <div class="mini-time">${fmtDateTime(l.t)}</div>
          </div>`
        )
        .join('')
    : '<div class="empty" style="padding:26px 0"><p>还没有操作记录</p></div>';

  const expiringRows = s.expiring.length
    ? s.expiring
        .map(
          (e) => `<div class="mini-row">
            <div class="grow">
              <div class="mini-title mono" style="font-size:12px">${esc(e.code)}</div>
              <div class="mini-sub">${esc(e.planName)} · 还剩 ${num(e.remaining)} 次</div>
            </div>
            <div class="mini-time">${daysLeft(e.expireAt)}</div>
          </div>`
        )
        .join('')
    : '<div class="empty" style="padding:26px 0"><p>未来 7 天没有到期的卡密</p></div>';

  const banner = s.usingDefaultPassword
    ? `<div class="banner warn">
        <span style="margin-top:1px">${icon('shield', 16)}</span>
        <div><b>当前使用默认管理密码</b>，知道地址的人都能进来发卡。上线前请在服务端 <code>.env</code> 里设置 <code>ADMIN_PASSWORD</code> 并重启。</div>
      </div>`
    : '';

  return `<section class="view">
    ${banner}
    <div class="stat-grid">
      <div class="stat">
        <div class="stat-label">卡密总数</div>
        <div class="stat-value">${num(t.total)}<span class="unit">张</span></div>
        <div class="stat-foot">未使用 <b>${num(t.unused)}</b> · 使用中 <b>${num(t.active)}</b> · 已用尽 <b>${num(t.exhausted)}</b></div>
      </div>
      <div class="stat">
        <div class="stat-label">今日核销</div>
        <div class="stat-value">${num(s.today.consume)}<span class="unit">次</span></div>
        <div class="stat-foot">今日激活 <b>${num(s.today.activate)}</b> 张 · 累计核销 <b>${num(t.usedTimes)}</b> 次</div>
      </div>
      <div class="stat">
        <div class="stat-label">剩余可用次数</div>
        <div class="stat-value">${num(t.remainingTimes)}<span class="unit">次</span></div>
        <div class="stat-foot">全部未消耗额度，已激活 ${num(t.activated)} 张</div>
      </div>
      <div class="stat">
        <div class="stat-label">已售标价合计</div>
        <div class="stat-value">¥${money(t.revenue)}</div>
        <div class="stat-foot">按激活时套餐标价估算，仅作参考</div>
      </div>
    </div>

    <div class="grid-2">
      <div class="card">
        <div class="card-head">
          <h2>近 7 日激活 / 核销</h2>
          <div class="legend">
            <span><i style="background:#1f6feb"></i>激活</span>
            <span><i style="background:#dbe8fd"></i>核销</span>
          </div>
        </div>
        <div class="chart">${trendBars}</div>
        ${hasTrend ? '' : '<div class="muted" style="text-align:center;font-size:11.5px;margin-top:-6px">还没有数据，激活并核销卡密后这里会出现趋势</div>'}
      </div>

      <div class="card">
        <div class="card-head"><h2>套餐分布</h2><span class="sub">按生成量</span></div>
        ${distRows || '<div class="empty" style="padding:36px 0"><p>还没有生成过卡密</p><div style="margin-top:12px"><button class="btn sm" data-action="gen-open">去生成</button></div></div>'}
      </div>
    </div>

    <div class="grid-2 even">
      <div class="card">
        <div class="card-head"><h2>最近操作</h2><a class="sub" href="#/logs">查看全部</a></div>
        ${logRows}
      </div>
      <div class="card flex-col">
        <div class="card-head"><h2>7 天内到期</h2><span class="sub">${s.expiring.length} 张</span></div>
        ${expiringRows}
        <div class="quick-actions">
          <button class="btn sm" data-action="gen-open">${icon('plus', 14)}生成卡密</button>
          <a class="btn sm" href="#/plans">${icon('box', 14)}套餐配置</a>
          <button class="btn sm" data-action="export">${icon('download', 14)}导出 CSV</button>
        </div>
        <div class="card-foot"><a class="link" href="#/codes">查看全部卡密 →</a></div>
      </div>
    </div>
  </section>`;
}

/* ---------------------------------------------------------------- 卡密 */

async function renderCodes() {
  const view = $('#view');
  const seq = ++state.renderSeq;
  view.innerHTML = skeleton();
  try {
    const [plansData, batchData] = await Promise.all([api('/plans'), api('/batches')]);
    if (seq !== state.renderSeq) return;
    state.plans = plansData.plans;
    state.batches = batchData.batches;
    view.innerHTML = codesShell();
    await loadCodes();
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    view.innerHTML = errorBox(err.message);
  }
}

function codesShell() {
  const f = state.filters;
  const planOpts = ['<option value="">全部套餐</option>']
    .concat(
      state.plans.map(
        (p) => `<option value="${esc(p.id)}" ${f.planId === p.id ? 'selected' : ''}>${esc(p.name)}</option>`
      )
    )
    .join('');

  const batchOpts = ['<option value="">全部批次</option>']
    .concat(
      state.batches.slice(0, 200).map(
        (b) =>
          `<option value="${esc(b.batchId)}" ${f.batchId === b.batchId ? 'selected' : ''}>${esc(b.planName)} · ${fmtDate(b.createdAt)} · ${b.codes} 张</option>`
      )
    )
    .join('');

  const statusOpts = ['<option value="">全部状态</option>']
    .concat(
      Object.entries(STATUS).map(
        ([k, v]) => `<option value="${k}" ${f.status === k ? 'selected' : ''}>${v[0]}</option>`
      )
    )
    .join('');

  return `<section class="view">
    <div class="toolbar">
      <div class="toolbar-left">
        <button class="btn primary" data-action="gen-open">${icon('plus', 16)}生成卡密</button>
        <button class="btn sm" data-action="bulk-delete" data-bulk="delete" disabled>批量删除</button>
        <span class="muted" style="font-size:11.5px;margin-left:2px" id="bulkHint"></span>
      </div>
      <div class="toolbar-right">
        <button class="btn" data-action="export">${icon('download', 16)}导出 CSV</button>
      </div>
    </div>

    <div class="filters">
      <input class="input search" placeholder="搜索卡密 / 设备 / 备注" data-filter="q" value="${esc(f.q)}">
      <select class="input" data-filter="planId">${planOpts}</select>
      <select class="input" data-filter="status">${statusOpts}</select>
      <select class="input" data-filter="batchId" style="width:220px">${batchOpts}</select>
      <button class="btn sm ghost" data-action="filter-reset">重置</button>
      <div class="spacer"></div>
      <span class="muted" style="font-size:12px" id="codeSummary">加载中…</span>
    </div>

    <div class="table-wrap"><div id="codesTable">${skeleton()}</div></div>
    <div class="pager" id="pager"></div>
  </section>`;
}

function currentQuery() {
  const f = state.filters;
  const params = new URLSearchParams();
  if (f.q) params.set('q', f.q);
  if (f.planId) params.set('planId', f.planId);
  if (f.status) params.set('status', f.status);
  if (f.batchId) params.set('batchId', f.batchId);
  params.set('page', f.page);
  params.set('size', f.size);
  return params;
}

async function loadCodes() {
  const box = $('#codesTable');
  if (!box) return;
  const seq = ++state.renderSeq;
  try {
    const data = await api(`/codes?${currentQuery().toString()}`);
    if (seq !== state.renderSeq) return;
    state.list = data;
    state.selected.clear();
    box.innerHTML = codesTable(data);
    const summary = $('#codeSummary');
    if (summary) {
      summary.textContent = `共 ${num(data.total)} 条 · 未使用 ${num(data.summary.unused)} · 使用中 ${num(data.summary.active)}`;
    }
    const pager = $('#pager');
    if (pager) pager.innerHTML = pagerHtml(data);
    syncBulk();
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    box.innerHTML = `<div class="empty"><div class="empty-ico">${icon('alert', 22)}</div><p>${esc(err.message)}</p></div>`;
  }
}

function codesTable(data) {
  if (!data.items.length) {
    return `<div class="empty">
      <div class="empty-ico">${icon('key', 22)}</div>
      <p>没有符合条件的卡密</p>
      <div style="margin-top:14px"><button class="btn sm" data-action="filter-reset">清除筛选</button></div>
    </div>`;
  }

  const rows = data.items
    .map((r) => {
      const expire = r.expireAt
        ? `${fmtDate(r.expireAt)}<div class="sub-time">${daysLeft(r.expireAt)}</div>`
        : '<span class="muted">—</span>';
      const device = r.deviceId
        ? `<span class="mono" style="font-size:11.5px" title="${esc(r.deviceId)}">${esc(shortId(r.deviceId))}</span>`
        : '<span class="muted">未绑定</span>';
      const note = r.note ? `<span title="${esc(r.note)}">${esc(r.note.slice(0, 14))}${r.note.length > 14 ? '…' : ''}</span>` : '<span class="muted">—</span>';
      return `<tr data-row="${esc(r.code)}">
        <td class="td-check"><input type="checkbox" data-check="${esc(r.code)}"></td>
        <td class="td-actions">
          <button class="icon-btn" title="复制卡密" data-action="copy" data-copy="${esc(r.code)}">${icon('copy', 15)}</button>
          ${r.deviceId ? `<button class="icon-btn" title="解绑设备" data-action="code-unbind" data-code="${esc(r.code)}">${icon('unlock', 15)}</button>` : ''}
          <button class="icon-btn danger" title="删除" data-action="code-del" data-code="${esc(r.code)}">${icon('trash', 15)}</button>
        </td>
        <td class="td-code mono">${esc(r.code)}</td>
        <td class="nowrap">${esc(r.planName || r.planId)}</td>
        <td class="quota"><b>${num(r.remaining)}</b><span> / ${num(r.total)}</span></td>
        <td>${statusChip(r.displayStatus)}</td>
        <td>${device}</td>
        <td class="nowrap" style="font-size:12px">${r.activatedAt ? fmtDate(r.activatedAt) : '<span class="muted">—</span>'}</td>
        <td class="nowrap" style="font-size:12px">${expire}</td>
        <td style="font-size:12px;max-width:130px;overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${note}</td>
      </tr>`;
    })
    .join('');

  return `<table>
    <thead>
      <tr>
        <th class="td-check"><input type="checkbox" data-check-all></th>
        <th>操作</th>
        <th>卡密</th>
        <th>套餐</th>
        <th>剩余 / 总次数</th>
        <th>状态</th>
        <th>绑定设备</th>
        <th>激活时间</th>
        <th>到期时间</th>
        <th>备注</th>
      </tr>
    </thead>
    <tbody>${rows}</tbody>
  </table>`;
}

function pagerHtml(data) {
  return `<div class="muted" style="font-size:12px">共 ${num(data.total)} 条 · 第 ${data.page} / ${data.pages} 页</div>
    <div class="pager-btns">
      <select class="input" data-filter="size" style="width:100px">
        ${[20, 50, 100].map((n) => `<option value="${n}" ${state.filters.size === n ? 'selected' : ''}>${n} 条/页</option>`).join('')}
      </select>
      <button class="btn sm" data-action="prev" ${data.page <= 1 ? 'disabled' : ''}>${icon('left', 14)}上一页</button>
      <button class="btn sm" data-action="next" ${data.page >= data.pages ? 'disabled' : ''}>下一页${icon('right', 14)}</button>
    </div>`;
}

function syncBulk() {
  const n = state.selected.size;
  $$('[data-bulk]').forEach((b) => {
    b.disabled = n === 0;
  });
  const hint = $('#bulkHint');
  if (hint) hint.textContent = n ? `已选 ${n} 条` : '';
}

/* ---------------------------------------------------------------- 套餐 */

async function renderPlans() {
  const view = $('#view');
  const seq = ++state.renderSeq;
  view.innerHTML = skeleton();
  try {
    const data = await api('/plans');
    if (seq !== state.renderSeq) return;
    state.plans = data.plans;
    view.innerHTML = `<section class="view">
      <div class="toolbar">
        <div class="toolbar-left">
          <button class="btn primary" data-action="plan-new">${icon('plus', 16)}新增套餐</button>
        </div>
        <div class="toolbar-right">
          <span class="muted" style="font-size:11.5px">改动实时生效，App 重新拉取套餐即可看到</span>
        </div>
      </div>

      <div class="plan-grid">
        ${state.plans.map(planCard).join('')}
      </div>

      <div class="card" style="margin-top:14px;background:#fbfcfe">
        <div style="font-size:12px;color:var(--ink-2);line-height:1.8">
          <b style="color:var(--ink)">改套餐不会动到老卡密。</b>
          每张卡密在生成时就把次数、有效期、价格快照存了下来，之后调价或改套餐只影响新生成的卡密。
          套餐停用后客户端不再展示，但已激活的卡密仍按原额度继续使用。
        </div>
      </div>
    </section>`;
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    view.innerHTML = errorBox(err.message);
  }
}

function planCard(p, index) {
  const unit = Number(p.unitPrice || 0).toFixed(2);
  return `<div class="plan-card ${p.highlight ? 'highlight' : ''} ${p.active === false ? 'inactive' : ''}">
    <div class="plan-tags">
      <span class="tag ${p.active === false ? 'off' : 'brand'}">${p.active === false ? '已停用' : '启用中'}</span>
      ${p.highlight ? '<span class="tag">主推</span>' : ''}
      <span class="spacer"></span>
      <span class="muted mono" style="font-size:11px">${esc(p.id)}</span>
    </div>
    <div class="plan-name">${esc(p.name)}</div>
    <div class="plan-price">
      <span class="cur">¥</span><span class="amount">${p.price}</span>
      <span class="unit">/ ${num(p.total)} 次</span>
    </div>
    <div class="plan-meta">
      <div><b>${num(p.total)}</b> 次</div>
      <div><b>${num(p.days)}</b> 天有效</div>
      <div>单价 <b>${unit}</b> 元</div>
    </div>
    <div class="plan-tagline">${esc(p.tagline) || '—'}</div>
    <div class="plan-usage">已生成 ${num(p.codes)} 张 · 已激活 ${num(p.activated)} 张</div>
    <div class="plan-actions">
      <button class="icon-btn" title="上移" data-action="plan-up" data-id="${esc(p.id)}" ${index === 0 ? 'disabled' : ''}>${icon('up', 15)}</button>
      <button class="icon-btn" title="下移" data-action="plan-down" data-id="${esc(p.id)}" ${index === state.plans.length - 1 ? 'disabled' : ''}>${icon('down', 15)}</button>
      <span class="spacer"></span>
      <button class="btn sm" data-action="plan-edit" data-id="${esc(p.id)}">编辑</button>
      <button class="btn sm" data-action="plan-toggle" data-id="${esc(p.id)}">${p.active === false ? '启用' : '停用'}</button>
      <button class="icon-btn danger" title="删除" data-action="plan-del" data-id="${esc(p.id)}">${icon('trash', 15)}</button>
    </div>
  </div>`;
}

function openPlanModal(plan = null) {
  const isEdit = Boolean(plan);
  const id = plan?.id || '';
  openModal(`<form id="planForm" data-id="${esc(id)}">
    <div class="modal-head">
      <div>
        <h3>${isEdit ? '编辑套餐' : '新增套餐'}</h3>
        <p>${isEdit ? '修改后立即生效，已生成的卡密不受影响' : '保存后客户端即可拉到这个套餐'}</p>
      </div>
      <button type="button" class="icon-btn" data-action="close-modal">${icon('x', 16)}</button>
    </div>
    <div class="modal-body">
      <div class="form-grid">
        <div class="field span2">
          <label>套餐名称 *</label>
          <input class="input" name="name" maxlength="24" required placeholder="如：主力包" value="${esc(plan?.name || '')}">
        </div>
        <div class="field">
          <label>标识 *</label>
          <input class="input mono" name="id" ${isEdit ? 'disabled' : ''} placeholder="如 month" value="${esc(id)}">
          <div class="hint">${isEdit ? '标识创建后不可改，卡密靠它关联套餐' : '小写字母、数字、短横线，留空自动生成'}</div>
        </div>
        <div class="field">
          <label>价格（元）*</label>
          <input class="input" name="price" type="number" min="0" step="0.01" required value="${plan?.price ?? 12}">
        </div>
        <div class="field">
          <label>总次数 *</label>
          <input class="input" name="total" type="number" min="1" step="1" required value="${plan?.total ?? 30}">
        </div>
        <div class="field">
          <label>有效期（天）*</label>
          <input class="input" name="days" type="number" min="1" step="1" required value="${plan?.days ?? 30}">
        </div>
        <div class="field span2">
          <label>副标题</label>
          <input class="input" name="tagline" maxlength="40" placeholder="一句话卖点，显示在 App 套餐卡下方" value="${esc(plan?.tagline || '')}">
        </div>
        <div class="span2"><div class="calc-line" id="planCalc"></div></div>
        <div class="span2" style="display:flex;gap:24px;align-items:center">
          <label class="switch"><input type="checkbox" name="active" ${plan?.active === false ? '' : 'checked'}>客户端可见</label>
          <label class="switch"><input type="checkbox" name="highlight" ${plan?.highlight ? 'checked' : ''}>设为主推</label>
        </div>
      </div>
    </div>
    <div class="modal-foot">
      <button type="button" class="btn" data-action="close-modal">取消</button>
      <button type="submit" class="btn primary">保存</button>
    </div>
  </form>`);

  updatePlanCalc();
}

function updatePlanCalc() {
  const form = $('#planForm');
  if (!form) return;
  const price = Number(field(form, 'price')?.value) || 0;
  const total = Number(field(form, 'total')?.value) || 0;
  const days = Number(field(form, 'days')?.value) || 0;
  const unit = total ? (price / total).toFixed(3) : '—';
  const perDay = days ? (total / days).toFixed(1) : '—';
  const el = $('#planCalc');
  if (el) {
    el.innerHTML = `<span>单价 <b>${unit}</b> 元/次</span><span>平均 <b>${perDay}</b> 次/天</span><span>${total && days ? `有效期 ${days} 天内可用 ${total} 次` : ''}</span>`;
  }
}

/* ---------------------------------------------------------------- 日志 */

async function renderLogs() {
  const view = $('#view');
  const seq = ++state.renderSeq;
  view.innerHTML = skeleton();
  try {
    const data = await api('/audit?limit=200');
    if (seq !== state.renderSeq) return;
    const rows = data.items
      .map(
        (l) => `<tr>
          <td class="nowrap" style="font-size:12px">${fmtDateTime(l.t)}</td>
          <td><span class="tag ${actionTone(l.action)}">${esc(l.action)}</span></td>
          <td class="mono" style="font-size:12px">${esc(l.target)}</td>
          <td style="font-size:12px;color:var(--ink-2)">${esc(l.detail || '—')}</td>
          <td class="muted mono" style="font-size:11.5px">${esc(String(l.ip || '').replace(/^::ffff:/, ''))}</td>
        </tr>`
      )
      .join('');

    view.innerHTML = `<section class="view">
      <div class="toolbar">
        <div class="toolbar-left"><span class="muted" style="font-size:12px">最近 ${data.items.length} 条 · 记录发卡、改套餐、封禁、删除等敏感操作</span></div>
        <div class="toolbar-right"><button class="btn sm" data-action="refresh">${icon('refresh', 15)}刷新</button></div>
      </div>
      <div class="table-wrap">
        ${data.items.length
          ? `<table><thead><tr><th style="width:150px">时间</th><th style="width:120px">操作</th><th style="width:200px">对象</th><th>详情</th><th style="width:130px">来源 IP</th></tr></thead><tbody>${rows}</tbody></table>`
          : `<div class="empty"><div class="empty-ico">${icon('list', 22)}</div><p>还没有操作记录</p></div>`}
      </div>
    </section>`;
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    view.innerHTML = errorBox(err.message);
  }
}

/* ---------------------------------------------------------------- 弹窗 */

let modalCloseCb = null;

function openModal(html) {
  $('#modalRoot').innerHTML = `<div class="overlay" data-overlay><div class="modal">${html}</div></div>`;
  modalCloseCb = null;
  const first = $('#modalRoot input:not([type=checkbox]):not([disabled]), #modalRoot select');
  if (first) setTimeout(() => first.focus(), 50);
}

function closeModal() {
  $('#modalRoot').innerHTML = '';
  const cb = modalCloseCb;
  modalCloseCb = null;
  if (cb) cb();
}

function confirmDialog({ title, text, confirmText = '确认', danger = false }) {
  return new Promise((resolve) => {
    openModal(`<div class="modal-head">
        <div><h3>${esc(title)}</h3><p>${esc(text)}</p></div>
        <button type="button" class="icon-btn" data-action="close-modal">${icon('x', 16)}</button>
      </div>
      <div class="modal-foot" style="border-top:none;padding-top:8px">
        <button type="button" class="btn" data-confirm="0">取消</button>
        <button type="button" class="btn ${danger ? 'danger' : 'primary'}" data-confirm="1">${esc(confirmText)}</button>
      </div>`);
    modalCloseCb = () => resolve(false);
    $$('[data-confirm]').forEach((btn) => {
      btn.onclick = () => {
        modalCloseCb = null;
        closeModal();
        resolve(btn.dataset.confirm === '1');
      };
    });
  });
}

/* ---------------------------------------------------------------- 生成卡密 */

function openGenerateModal() {
  const active = state.plans.filter((p) => p.active !== false);
  const list = active.length ? active : state.plans;
  if (!list.length) {
    toast('还没有可用套餐，请先到「套餐配置」创建一个', true);
    return;
  }
  const preferred = list.find((p) => p.highlight) || list[0];
  const opts = list
    .map(
      (p) =>
        `<option value="${esc(p.id)}" ${p.id === preferred.id ? 'selected' : ''}>${esc(p.name)} · ¥${p.price} · ${p.total} 次 · ${p.days} 天</option>`
    )
    .join('');

  openModal(`<form id="genForm">
    <div class="modal-head">
      <div><h3>生成卡密</h3><p>卡密可随时在列表里按批次导出，不会丢</p></div>
      <button type="button" class="icon-btn" data-action="close-modal">${icon('x', 16)}</button>
    </div>
    <div class="modal-body">
      <div class="field">
        <label>选择套餐 *</label>
        <select class="input" name="planId">${opts}</select>
      </div>

      <div class="field" style="margin-top:14px">
        <label>生成数量 *</label>
        <input class="input" name="count" type="number" min="1" max="2000" step="1" value="20" required>
        <div class="quick-counts">
          ${[10, 20, 50, 100, 200].map((n) => `<button type="button" data-count="${n}">${n}</button>`).join('')}
        </div>
      </div>

      <div class="field" style="margin-top:14px">
        <label>批次备注</label>
        <input class="input" name="note" maxlength="40" placeholder="如：淘宝首批 / 双十一活动">
        <div class="hint">会一并写进导出文件，方便对账</div>
      </div>

      <div class="calc-line" id="genCalc" style="margin-top:14px"></div>
    </div>
    <div class="modal-foot">
      <button type="button" class="btn" data-action="close-modal">取消</button>
      <button type="submit" class="btn primary">生成</button>
    </div>
  </form>`);

  updateGenCalc();
}

function updateGenCalc() {
  const form = $('#genForm');
  if (!form) return;
  const plan = state.plans.find((p) => p.id === field(form, 'planId')?.value);
  const count = Number(field(form, 'count')?.value) || 0;
  const el = $('#genCalc');
  if (!el || !plan) return;
  const unit = plan.total ? (plan.price / plan.total).toFixed(2) : '—';
  el.innerHTML = `<span>单价 <b>${unit}</b> 元/次</span><span>每张 <b>${plan.total}</b> 次 / <b>${plan.days}</b> 天</span><span>按标价合计 <b>¥${(plan.price * count).toFixed(2)}</b></span>`;
}

async function submitGenerate(form) {
  const planId = field(form, 'planId').value;
  const count = Number(field(form, 'count').value);
  const note = field(form, 'note').value.trim();
  const btn = form.querySelector('button[type=submit]');

  if (!Number.isInteger(count) || count < 1 || count > 2000) {
    toast('数量需为 1–2000 的整数', true);
    return;
  }

  btn.disabled = true;
  btn.textContent = '生成中…';
  try {
    const data = await api('/codes', { method: 'POST', body: { planId, count, note } });
    state.lastGen = data;
    showGenerateResult(data, note);
    state.batches = [];
    if (state.view === 'codes') loadCodes();
  } catch (err) {
    toast(err.message, true);
    btn.disabled = false;
    btn.textContent = '生成';
  }
}

function showGenerateResult(data, note) {
  const plan = data.plan;
  openModal(`<div class="modal-head">
      <div><h3>已生成 ${data.created} 张卡密</h3><p>${esc(plan.name)} · ${plan.total} 次 / ${plan.days} 天 · 批次 ${esc(data.batchId)}</p></div>
      <button type="button" class="icon-btn" data-action="close-modal">${icon('x', 16)}</button>
    </div>
    <div class="modal-body">
      <div class="code-result-bar">
        <span>${icon('shield', 18)}</span>
        <div><b>${data.created}</b> 张可用卡密已入库，随时可在列表按批次导出</div>
      </div>
      <div class="code-box mono" id="genCodeBox">${esc(data.codes.join('\n'))}</div>
      ${note ? `<div class="hint" style="margin-top:10px;color:var(--ink-3);font-size:11.5px">批次备注：${esc(note)}</div>` : ''}
    </div>
    <div class="modal-foot">
      <button type="button" class="btn" data-action="gen-copy">${icon('copy', 15)}复制全部</button>
      <button type="button" class="btn" data-action="gen-download">${icon('download', 15)}下载 CSV</button>
      <button type="button" class="btn primary" data-action="close-modal">完成</button>
    </div>`);
}

/* ---------------------------------------------------------------- 卡密操作 */

async function deleteCode(code) {
  const ok = await confirmDialog({
    title: '删除这张卡密？',
    text: `删除后 ${code} 立即失效且无法恢复。卡密生成后不支持改次数、改到期或禁用，发错了只能删掉重发。`,
    confirmText: '确认删除',
    danger: true
  });
  if (!ok) return;
  try {
    await api(`/codes/${encodeURIComponent(code)}`, { method: 'DELETE' });
    closeModal();
    toast('已删除');
    if (state.view === 'codes') loadCodes();
  } catch (err) {
    toast(err.message, true);
  }
}

async function bulkDelete() {
  const codes = [...state.selected];
  if (!codes.length) return;

  const ok = await confirmDialog({
    title: `删除 ${codes.length} 张卡密？`,
    text: '删除后立即失效且不可恢复。卡密不支持批量禁用或改次数，确认这批作废再删。',
    confirmText: '确认删除',
    danger: true
  });
  if (!ok) return;

  try {
    const data = await api('/codes/bulk', { method: 'POST', body: { codes, action: 'delete' } });
    toast(`已删除 ${data.affected} 张`);
    state.selected.clear();
    loadCodes();
  } catch (err) {
    toast(err.message, true);
  }
}

/* ---------------------------------------------------------------- 套餐操作 */

async function savePlan(form) {
  const id = form.dataset.id;
  const payload = {
    name: field(form, 'name').value.trim(),
    price: Number(field(form, 'price').value),
    total: Number(field(form, 'total').value),
    days: Number(field(form, 'days').value),
    tagline: field(form, 'tagline').value.trim(),
    active: field(form, 'active').checked,
    highlight: field(form, 'highlight').checked
  };
  if (!payload.name) return toast('请填写套餐名称', true);
  if (!Number.isInteger(payload.total) || payload.total < 1) return toast('次数需为大于 0 的整数', true);
  if (!Number.isInteger(payload.days) || payload.days < 1) return toast('有效期需为大于 0 的整数', true);
  if (!Number.isFinite(payload.price) || payload.price < 0) return toast('价格不合法', true);

  const btn = form.querySelector('button[type=submit]');
  btn.disabled = true;
  btn.textContent = '保存中…';
  try {
    if (id) {
      await api(`/plans/${encodeURIComponent(id)}`, { method: 'PUT', body: payload });
    } else {
      const newId = field(form, 'id').value.trim();
      await api('/plans', { method: 'POST', body: { ...payload, id: newId || undefined } });
    }
    closeModal();
    toast('套餐已保存');
    renderPlans();
  } catch (err) {
    toast(err.message, true);
    btn.disabled = false;
    btn.textContent = '保存';
  }
}

async function deletePlan(id) {
  const plan = state.plans.find((p) => p.id === id);
  const ok = await confirmDialog({
    title: `删除套餐「${plan?.name || id}」？`,
    text: '只有从未生成过卡密的套餐可以删除。已有卡密的套餐请改为「停用」。',
    confirmText: '确认删除',
    danger: true
  });
  if (!ok) return;
  try {
    await api(`/plans/${encodeURIComponent(id)}`, { method: 'DELETE' });
    toast('套餐已删除');
    renderPlans();
  } catch (err) {
    toast(err.message, true);
  }
}

async function togglePlan(id) {
  const plan = state.plans.find((p) => p.id === id);
  if (!plan) return;
  try {
    await api(`/plans/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: { active: plan.active === false }
    });
    toast(plan.active === false ? '已启用' : '已停用，客户端不再展示该套餐');
    renderPlans();
  } catch (err) {
    toast(err.message, true);
  }
}

async function movePlan(id, dir) {
  const ids = state.plans.map((p) => p.id);
  const i = ids.indexOf(id);
  const j = i + dir;
  if (i < 0 || j < 0 || j >= ids.length) return;
  [ids[i], ids[j]] = [ids[j], ids[i]];
  try {
    await api('/plans/reorder', { method: 'POST', body: { ids } });
    renderPlans();
  } catch (err) {
    toast(err.message, true);
  }
}

/* ---------------------------------------------------------------- 导出 */

async function exportCodes(useFilters = true) {
  const params = new URLSearchParams();
  if (useFilters) {
    if (state.filters.q) params.set('q', state.filters.q);
    if (state.filters.planId) params.set('planId', state.filters.planId);
    if (state.filters.status) params.set('status', state.filters.status);
    if (state.filters.batchId) params.set('batchId', state.filters.batchId);
  }
  try {
    await downloadCsv(`/codes/export?${params.toString()}`, 'locator-codes.csv');
    toast('CSV 已开始下载');
  } catch (err) {
    toast(err.message, true);
  }
}

function downloadGenerated() {
  const data = state.lastGen;
  if (!data) return;
  const header = '卡密,套餐,次数,有效期天数\n';
  const rows = data.codes
    .map((c) => `${c},${data.plan.name},${data.plan.total},${data.plan.days}`)
    .join('\n');
  downloadText(`\uFEFF${header}${rows}\n`, `locator-${data.batchId}.csv`);
  toast('CSV 已开始下载');
}

/* ---------------------------------------------------------------- 事件 */

function debounce(fn, ms) {
  let timer = null;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), ms);
  };
}

/* ---------------------------------------------------------------- 版本发布 */

/** 当前选中的 APK，选文件与点上传之间用它中转 */
let pendingApk = null;

function fmtSize(bytes) {
  if (!bytes) return '—';
  if (bytes >= 1048576) return `${(bytes / 1048576).toFixed(1)} MB`;
  return `${Math.round(bytes / 1024)} KB`;
}

async function renderReleases() {
  const view = $('#view');
  const seq = ++state.renderSeq;
  view.innerHTML = skeleton();
  try {
    const data = await api('/releases');
    if (seq !== state.renderSeq) return;

    const rows = data.releases
      .map(
        (r) => `<tr>
          <td><strong>${esc(r.versionName)}</strong></td>
          <td class="mono">${r.versionCode}</td>
          <td class="mono" style="font-size:12px">${fmtSize(r.size)}</td>
          <td class="nowrap" style="font-size:12px">${fmtDateTime(r.createdAt)}</td>
          <td style="font-size:12px;color:var(--ink-2);max-width:260px">${esc(r.notes || '—')}</td>
          <td class="nowrap">
            <button class="btn sm" data-action="copy-release" data-id="${r.id}">复制链接</button>
            <button class="btn sm" data-action="delete-release" data-id="${r.id}" data-name="${esc(r.versionName)}">删除</button>
          </td>
        </tr>`
      )
      .join('');

    view.innerHTML = `<section class="view">
      <div class="card" style="padding:18px">
        <div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:14px">
          <div>
            <div style="font-weight:600;font-size:14px">发布新版本</div>
            <div class="muted" style="font-size:12px;margin-top:2px">上传签名后的 APK，手机端通过 /v1/app/latest 检查更新</div>
          </div>
        </div>

        <div style="display:grid;grid-template-columns:150px 130px 1fr;gap:12px">
          <div class="field" style="margin:0">
            <label>版本号</label>
            <input class="input" id="relName" placeholder="0.8.0" autocomplete="off">
          </div>
          <div class="field" style="margin:0">
            <label>versionCode</label>
            <input class="input" id="relCode" type="number" placeholder="16" autocomplete="off">
          </div>
          <div class="field" style="margin:0">
            <label>更新说明</label>
            <input class="input" id="relNotes" placeholder="修了哪些问题" autocomplete="off">
          </div>
        </div>

        <div style="display:flex;align-items:center;gap:10px;margin-top:14px;flex-wrap:wrap">
          <input type="file" id="relFile" accept=".apk,application/vnd.android.package-archive" style="display:none">
          <button class="btn" data-action="pick-apk">${icon('download', 15)}选择 APK</button>
          <span id="relFileName" class="muted" style="font-size:12px">未选择文件</span>
          <div style="flex:1"></div>
          <button class="btn primary" data-action="upload-apk" id="relUploadBtn" disabled>上传并发布</button>
        </div>

        <div id="relProgressWrap" style="display:none;margin-top:12px;height:6px;border-radius:6px;background:var(--line);overflow:hidden">
          <div id="relBar" style="height:100%;width:0;background:var(--brand);transition:width .2s"></div>
        </div>
      </div>

      <div class="table-wrap" style="margin-top:14px">
        ${data.releases.length
          ? `<table><thead><tr>
              <th style="width:120px">版本</th>
              <th style="width:90px">Code</th>
              <th style="width:90px">大小</th>
              <th style="width:150px">发布时间</th>
              <th>更新说明</th>
              <th style="width:180px">操作</th>
            </tr></thead><tbody>${rows}</tbody></table>`
          : `<div class="empty"><div class="empty-ico">${icon('download', 22)}</div><p>还没有发布过安装包</p></div>`}
      </div>
    </section>`;
  } catch (err) {
    if (seq !== state.renderSeq || err.status === 401) return;
    view.innerHTML = errorBox(err.message);
  }
}

/** fetch 不支持上传进度，这里用 XHR 换一个进度回调 */
function uploadRelease(file, name, code, notes, onProgress) {
  return new Promise((resolve, reject) => {
    const qs = new URLSearchParams({ name, code: String(code), notes });
    const xhr = new XMLHttpRequest();
    xhr.open('POST', `/v1/admin/releases?${qs.toString()}`);
    xhr.setRequestHeader('Content-Type', 'application/octet-stream');
    if (getToken()) xhr.setRequestHeader('Authorization', `Bearer ${getToken()}`);
    xhr.upload.onprogress = (e) => {
      if (e.lengthComputable && onProgress) onProgress(e.loaded / e.total);
    };
    xhr.onload = () => {
      let data = {};
      try { data = JSON.parse(xhr.responseText || '{}'); } catch { /* 非 JSON 说明网关挡了 */ }
      if (xhr.status === 401) {
        clearToken();
        window.dispatchEvent(new CustomEvent('auth:expired'));
        return reject(new ApiError('登录已失效，请重新登录', 401));
      }
      if (xhr.status >= 200 && xhr.status < 300 && data.ok) return resolve(data);
      return reject(new ApiError(data.message || `上传失败（${xhr.status}）`, xhr.status));
    };
    xhr.onerror = () => reject(new ApiError('上传中断，检查网络或服务端大小限制', 0));
    xhr.send(file);
  });
}

async function doUploadApk() {
  const name = ($('#relName')?.value || '').trim();
  const code = Number($('#relCode')?.value || 0);
  const notes = ($('#relNotes')?.value || '').trim();

  if (!pendingApk) return toast('先选择 APK 文件', true);
  if (!name) return toast('填写版本号，例如 0.8.0', true);
  if (!code) return toast('填写 versionCode（要和 App 里的 versionCode 一致）', true);

  const btn = $('#relUploadBtn');
  const wrap = $('#relProgressWrap');
  const bar = $('#relBar');
  if (btn) btn.disabled = true;
  if (wrap) wrap.style.display = 'block';
  if (bar) bar.style.width = '0%';

  try {
    await uploadRelease(pendingApk, name, code, notes, (p) => {
      if (bar) bar.style.width = `${Math.round(p * 100)}%`;
    });
    pendingApk = null;
    toast('已发布');
    renderReleases();
  } catch (err) {
    toast(err.message, true);
    if (wrap) wrap.style.display = 'none';
    if (btn) btn.disabled = false;
  }
}

async function deleteRelease(id) {
  if (!confirm('删除这个版本？已分发出去的链接会立即失效。')) return;
  try {
    await api(`/releases/${id}`, { method: 'DELETE' });
    toast('已删除');
    renderReleases();
  } catch (err) {
    toast(err.message, true);
  }
}

function copyReleaseLink(id) {
  const url = `${location.origin}/v1/app/download/${id}`;
  copyText(url);
}

async function handleAction(action, el) {
  switch (action) {
    case 'logout':
      clearToken();
      state.plans = [];
      state.list = null;
      showLogin();
      toast('已退出登录');
      break;
    case 'refresh':
      setView(state.view);
      break;
    case 'pick-apk':
      $('#relFile')?.click();
      break;
    case 'upload-apk':
      doUploadApk();
      break;
    case 'copy-release':
      copyReleaseLink(el.dataset.id);
      break;
    case 'delete-release':
      deleteRelease(el.dataset.id);
      break;
    case 'close-modal':
      closeModal();
      break;
    case 'copy':
      copyText(el.dataset.copy || '');
      break;
    case 'gen-open':
      openGenerateModal();
      break;
    case 'gen-copy':
      if (state.lastGen) copyText(state.lastGen.codes.join('\n'));
      break;
    case 'gen-download':
      downloadGenerated();
      break;
    case 'export':
      exportCodes(state.view === 'codes');
      break;
    case 'filter-reset':
      state.filters = { q: '', planId: '', status: '', batchId: '', page: 1, size: state.filters.size };
      if (state.view === 'codes') renderCodes();
      break;
    case 'prev':
      if (state.list && state.filters.page > 1) {
        state.filters.page -= 1;
        loadCodes();
      }
      break;
    case 'next':
      if (state.list && state.filters.page < state.list.pages) {
        state.filters.page += 1;
        loadCodes();
      }
      break;
    case 'code-unbind': {
      const code = el.dataset.code;
      const ok = await confirmDialog({
        title: '解绑这台设备？',
        text: `解绑后 ${code} 可在新设备重新激活，换绑次数清零；使用次数和到期时间不受影响。`,
        confirmText: '解绑'
      });
      if (!ok) break;
      try {
        await api(`/codes/${encodeURIComponent(code)}/unbind`, { method: 'POST' });
        toast('已解绑，用户可在新设备重新激活');
        if (state.view === 'codes') loadCodes();
      } catch (err) {
        toast(err.message, true);
      }
      break;
    }
    case 'code-del':
      deleteCode(el.dataset.code);
      break;
    case 'bulk-delete':
      bulkDelete();
      break;
    case 'plan-new':
      openPlanModal();
      break;
    case 'plan-edit': {
      const plan = state.plans.find((p) => p.id === el.dataset.id);
      if (plan) openPlanModal(plan);
      break;
    }
    case 'plan-del':
      deletePlan(el.dataset.id);
      break;
    case 'plan-toggle':
      togglePlan(el.dataset.id);
      break;
    case 'plan-up':
      movePlan(el.dataset.id, -1);
      break;
    case 'plan-down':
      movePlan(el.dataset.id, 1);
      break;
    default:
      break;
  }
}

function wireEvents() {
  document.addEventListener('click', (e) => {
    const nav = e.target.closest('[data-nav]');
    if (nav) {
      e.preventDefault();
      if (location.hash !== nav.getAttribute('href')) location.hash = nav.getAttribute('href');
      else setView(nav.dataset.nav);
      return;
    }

    const quick = e.target.closest('[data-count]');
    if (quick) {
      const input = $('#genForm input[name=count]');
      if (input) {
        input.value = quick.dataset.count;
        updateGenCalc();
      }
      return;
    }

    const actionEl = e.target.closest('[data-action]');
    if (actionEl && !actionEl.disabled) {
      if (actionEl.dataset.action === 'close-modal') {
        closeModal();
        return;
      }
      handleAction(actionEl.dataset.action, actionEl);
      return;
    }

    if (e.target.dataset.overlay !== undefined) closeModal();
  });

  document.addEventListener('submit', (e) => {
    const form = e.target;
    // 必须用 getAttribute：表单里有 name="id" 的输入框时，form.id 会被具名控件覆盖
    const formId = form.getAttribute('id');
    if (formId === 'loginForm') return handleLogin(e);
    if (formId === 'genForm') {
      e.preventDefault();
      return submitGenerate(form);
    }
    if (formId === 'planForm') {
      e.preventDefault();
      return savePlan(form);
    }
    if (formId === 'codeForm') {
      // 卡密表单已随「卡密不可改」一起撤掉，这里只做兜底，不再提交任何修改
      e.preventDefault();
      return closeModal();
    }
    return undefined;
  });

  const onFilterChange = (el) => {
    const key = el.dataset.filter;
    if (!key) return;
    if (key === 'size') {
      state.filters.size = Number(el.value);
      state.filters.page = 1;
    } else if (key === 'q') {
      state.filters.q = el.value.trim();
      state.filters.page = 1;
    } else {
      state.filters[key] = el.value;
      state.filters.page = 1;
    }
    loadCodes();
  };

  document.addEventListener('change', (e) => {
    const el = e.target;

    if (el.id === 'relFile') {
      const file = el.files && el.files[0];
      pendingApk = file || null;
      const label = $('#relFileName');
      if (label) {
        label.textContent = file ? `${file.name} · ${fmtSize(file.size)}` : '未选择文件';
      }
      const btn = $('#relUploadBtn');
      if (btn) btn.disabled = !file;
      // 文件名里通常带版本号，填一个省得手打；用户可改
      const nameInput = $('#relName');
      if (file && nameInput && !nameInput.value.trim()) {
        const m = /(\d+\.\d+(?:\.\d+)?)/.exec(file.name);
        if (m) nameInput.value = m[1];
      }
      return;
    }

    if (el.dataset.filter) {
      onFilterChange(el);
      return;
    }
    if (el.dataset.checkAll !== undefined) {
      const checked = el.checked;
      $$('[data-check]').forEach((cb) => {
        cb.checked = checked;
        if (checked) state.selected.add(cb.dataset.check);
        else state.selected.delete(cb.dataset.check);
        cb.closest('tr')?.classList.toggle('checked', checked);
      });
      syncBulk();
      return;
    }
    if (el.dataset.check) {
      if (el.checked) state.selected.add(el.dataset.check);
      else state.selected.delete(el.dataset.check);
      el.closest('tr')?.classList.toggle('checked', el.checked);
      syncBulk();
      return;
    }
    if (el.id === 'genForm' || el.form?.getAttribute('id') === 'genForm') updateGenCalc();
    if (el.form?.getAttribute('id') === 'planForm') updatePlanCalc();
  });

  document.addEventListener('input', (e) => {
    const el = e.target;
    if (el.dataset.filter === 'q') {
      debounceFilter(el.value);
      return;
    }
    if (el.form?.getAttribute('id') === 'genForm') updateGenCalc();
    if (el.form?.getAttribute('id') === 'planForm') updatePlanCalc();
  });

  const debounceFilter = debounce((value) => {
    state.filters.q = value.trim();
    state.filters.page = 1;
    loadCodes();
  }, 320);

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && $('#modalRoot').innerHTML) closeModal();
  });

  window.addEventListener('hashchange', () => {
    if ($('#app').classList.contains('hidden')) return;
    setView(hashView());
  });

  window.addEventListener('auth:expired', () => {
    showLogin('登录已失效，请重新登录');
  });
}

/* ---------------------------------------------------------------- 启动 */

async function checkHealth() {
  try {
    const res = await fetch('/health');
    const ok = res.ok;
    $('#healthText').textContent = ok ? '服务运行中' : '服务异常';
    $('.pulse')?.classList.toggle('off', !ok);
  } catch {
    $('#healthText').textContent = '服务未连接';
    $('.pulse')?.classList.add('off');
  }
}

function paintIcons() {
  $$('[data-icon]').forEach((el) => {
    el.innerHTML = icon(el.dataset.icon, 18);
  });
}

async function boot() {
  paintIcons();
  wireEvents();

  if (!getToken()) {
    showLogin();
    return;
  }

  try {
    const me = await api('/me');
    state.me = me;
    showApp();
    if (!location.hash) location.hash = '#/dashboard';
    setView(hashView());
    checkHealth();
  } catch (err) {
    if (err.status === 401) return;
    showLogin(err.message || '无法连接服务端');
  }
}

boot();
