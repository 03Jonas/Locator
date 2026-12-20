/**
 * 后台 UI 冒烟测试：真实浏览器里点一遍关键路径，抓 JS 报错。
 *
 * 前置：服务已启动 + 无头浏览器开了 --remote-debugging-port
 * 用法：node design/ui-smoke.mjs
 */
const CDP = process.env.CDP || 'http://127.0.0.1:9333';
const BASE = process.env.ADMIN_BASE || 'http://127.0.0.1:8787';
if (!process.env.ADMIN_PASSWORD) throw new Error('请设置 ADMIN_PASSWORD 环境变量（与服务端 .env 一致）');
const PASSWORD = process.env.ADMIN_PASSWORD;

const version = await fetch(`${CDP}/json/version`).then((r) => r.json());
const ws = new WebSocket(version.webSocketDebuggerUrl);
let seq = 0;
const pending = new Map();
const problems = [];

ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.method === 'Runtime.exceptionThrown') {
    problems.push(`EXCEPTION: ${msg.params.exceptionDetails?.exception?.description || msg.params.exceptionDetails?.text}`);
  }
  if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
    problems.push(`CONSOLE: ${msg.params.args.map((a) => a.value ?? a.description).join(' ')}`);
  }
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id);
    pending.delete(msg.id);
    if (msg.error) reject(new Error(msg.error.message));
    else resolve(msg.result);
  }
});

await new Promise((r) => ws.addEventListener('open', r, { once: true }));

function send(method, params = {}, sessionId) {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }));
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
await send('Page.enable', {}, sessionId);
await send('Runtime.enable', {}, sessionId);
await send(
  'Emulation.setDeviceMetricsOverride',
  { width: 1560, height: 1020, deviceScaleFactor: 1, mobile: false },
  sessionId
);

const login = await fetch(`${BASE}/v1/admin/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ password: PASSWORD })
}).then((r) => r.json());

async function evaluate(expression) {
  const res = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true }, sessionId);
  if (res.exceptionDetails) {
    problems.push(`EVAL: ${res.exceptionDetails.text} ${res.exceptionDetails.exception?.description || ''}`);
    return null;
  }
  return res.result.value;
}

const results = [];
function check(name, ok, detail = '') {
  results.push({ name, ok, detail });
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? ` — ${detail}` : ''}`);
}

// 登录
await send('Page.navigate', { url: `${BASE}/admin/` }, sessionId);
await sleep(800);
await evaluate(`localStorage.setItem('locator.admin.token', ${JSON.stringify(login.token)}); location.href = '${BASE}/admin/?smoke=1#/dashboard';`);
await sleep(1800);
check('进入后台并渲染概览', (await evaluate(`!!document.querySelector('.stat-grid')`)) === true);

// 卡密页
await evaluate(`location.hash = '#/codes'`);
await sleep(1200);
const rowCount = await evaluate(`document.querySelectorAll('#codesTable tbody tr').length`);
check('卡密列表渲染', rowCount > 0, `${rowCount} 行`);

// 生成 2 张
await evaluate(`document.querySelector('[data-action="gen-open"]').click()`);
await sleep(400);
check('生成弹窗打开', (await evaluate(`!!document.querySelector('#genForm')`)) === true);
await evaluate(`document.querySelector('#genForm input[name=count]').value = '2'; document.querySelector('#genForm input[name=note]').value = 'UI 冒烟'; document.querySelector('#genForm').requestSubmit();`);
await sleep(1600);
const resultText = await evaluate(`document.querySelector('#modalRoot .modal-head h3')?.textContent || ''`);
check('生成结果弹窗', resultText.includes('已生成'), resultText);
const genCodes = await evaluate(`document.querySelector('#genCodeBox')?.textContent.trim().split('\\n').length || 0`);
check('结果包含 2 条卡密', genCodes === 2, `${genCodes} 条`);

await evaluate(`document.querySelector('[data-action="close-modal"]').click()`);
await sleep(1200);

// 只筛出冒烟批次，做批量禁用 + 批量删除（顺带清理测试数据）
await evaluate(`(() => {
  const i = document.querySelector('[data-filter="q"]');
  i.value = 'UI 冒烟';
  i.dispatchEvent(new Event('input', { bubbles: true }));
})()`);
await sleep(1000);
const filtered = await evaluate(`document.querySelectorAll('#codesTable tbody tr').length`);
check('搜索筛选生效', filtered === 2, `${filtered} 行`);

await evaluate(`document.querySelector('[data-check-all]').click()`);
await sleep(200);
const bulkHint = await evaluate(`document.querySelector('#bulkHint').textContent`);
check('全选联动', bulkHint.includes('已选 2'), bulkHint);

await evaluate(`document.querySelector('[data-action="bulk-disable"]').click()`);
await sleep(1300);
const allDisabled = await evaluate(`[...document.querySelectorAll('#codesTable .chip')].every(c => c.textContent === '已禁用')`);
check('批量禁用生效', allDisabled === true);

await evaluate(`document.querySelector('[data-check-all]').click()`);
await sleep(200);
await evaluate(`document.querySelector('[data-action="bulk-delete"]').click()`);
await sleep(400);
await evaluate(`document.querySelector('[data-confirm="1"]').click()`);
await sleep(1400);
const cleared = await evaluate(`document.querySelector('#codesTable').innerText.includes('没有符合条件的卡密')`);
check('批量删除并清空测试数据', cleared === true);

// 套餐页新增
await evaluate(`location.hash = '#/plans'`);
await sleep(1400);
const before = await evaluate(`document.querySelectorAll('.plan-card[data-action="plan-new"]').length + document.querySelectorAll('.plan-card [data-action="plan-edit"]').length`);
await evaluate(`document.querySelector('[data-action="plan-new"]').click()`);
await sleep(400);
await evaluate(`(() => {
  const f = document.querySelector('#planForm');
  f.elements.namedItem('name').value = '冒烟包';
  f.elements.namedItem('id').value = 'smoke';
  f.elements.namedItem('price').value = '3';
  f.elements.namedItem('total').value = '5';
  f.elements.namedItem('days').value = '2';
  f.elements.namedItem('tagline').value = '临时验证';
  f.requestSubmit();
})()`);
await sleep(1500);
const hasSmoke = await evaluate(`[...document.querySelectorAll('.plan-name')].some(el => el.textContent === '冒烟包')`);
check('新增套餐并出现在列表', hasSmoke === true);

// 停用套餐
await evaluate(`(() => {
  const card = [...document.querySelectorAll('.plan-card')].find(c => c.textContent.includes('冒烟包'));
  card?.querySelector('[data-action="plan-toggle"]')?.click();
})()`);
await sleep(1200);
const inactive = await evaluate(`[...document.querySelectorAll('.plan-card.inactive .plan-name')].some(el => el.textContent === '冒烟包')`);
check('套餐停用生效', inactive === true);

// 删除套餐
await evaluate(`(() => {
  const card = [...document.querySelectorAll('.plan-card')].find(c => c.textContent.includes('冒烟包'));
  card?.querySelector('[data-action="plan-del"]')?.click();
})()`);
await sleep(400);
await evaluate(`document.querySelector('[data-confirm="1"]').click()`);
await sleep(1300);
const gone = await evaluate(`![...document.querySelectorAll('.plan-name')].some(el => el.textContent === '冒烟包')`);
check('删除空套餐', gone === true);

// 日志页
await evaluate(`location.hash = '#/logs'`);
await sleep(1200);
const logText = await evaluate(`document.querySelector('#view').innerText`);
check('日志页渲染', logText.includes('生成卡密') && logText.includes('删除套餐'));

// 退出
await send('Page.navigate', { url: `${BASE}/admin/#/dashboard` }, sessionId);
await sleep(600);

const realProblems = problems.filter(
  (p) => !p.includes('favicon') && !p.includes('Failed to load resource')
);
check('无 JS 异常', realProblems.length === 0, realProblems.join(' | '));

const failed = results.filter((r) => !r.ok);
console.log(`\n${results.length - failed.length}/${results.length} 通过`);
if (failed.length) process.exitCode = 1;

ws.close();
