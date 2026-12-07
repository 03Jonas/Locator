/**
 * 后台截图脚本（开发用）
 *
 * 前置：用 --remote-debugging-port=9333 起一个无头 Edge/Chrome
 * 用法：node design/shot-admin.mjs <输出目录>
 *
 * 刻意不写死浏览器路径，端口也不写死，便于换机。
 */
import fs from 'node:fs';
import path from 'node:path';

const CDP = process.env.CDP || 'http://127.0.0.1:9333';
const BASE = process.env.ADMIN_BASE || 'http://127.0.0.1:8787';
const OUT = process.argv[2] || 'design/shots';

fs.mkdirSync(OUT, { recursive: true });

const version = await fetch(`${CDP}/json/version`).then((r) => r.json());
const ws = new WebSocket(version.webSocketDebuggerUrl);

let seq = 0;
const pending = new Map();

ws.addEventListener('message', (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && pending.has(msg.id)) {
    const { resolve, reject } = pending.get(msg.id);
    pending.delete(msg.id);
    if (msg.error) reject(new Error(msg.error.message));
    else resolve(msg.result);
  }
});

await new Promise((resolve) => ws.addEventListener('open', resolve, { once: true }));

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
  { width: 1560, height: 1020, deviceScaleFactor: 2, mobile: false },
  sessionId
);

async function goto(url) {
  await send('Page.navigate', { url }, sessionId);
  await sleep(900);
}

async function evaluate(expression) {
  return send('Runtime.evaluate', { expression, awaitPromise: true }, sessionId);
}

async function shot(name) {
  const { data } = await send('Page.captureScreenshot', { format: 'png' }, sessionId);
  const file = path.join(OUT, `${name}.png`);
  fs.writeFileSync(file, Buffer.from(data, 'base64'));
  console.log(`saved ${file}`);
}

const login = await fetch(`${BASE}/v1/admin/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ password: process.env.ADMIN_PASSWORD || '<removed-default-pwd>' })
}).then((r) => r.json());

if (!login.ok) {
  console.error('登录失败：', login.message);
  process.exit(1);
}

// 1. 登录页
await evaluate('localStorage.clear()');
await goto(`${BASE}/admin/`);
await shot('admin-login');

// 2. 注入 token 后进入概览
await evaluate(`localStorage.setItem('locator.admin.token', ${JSON.stringify(login.token)}); location.reload();`);
await sleep(1600);
await shot('admin-dashboard');

// 3. 其他页面
for (const [view, name] of [
  ['#/codes', 'admin-codes'],
  ['#/plans', 'admin-plans'],
  ['#/logs', 'admin-logs']
]) {
  await evaluate(`location.hash = '${view}'`);
  await sleep(1100);
  await shot(name);
}

// 4. 生成弹窗
await evaluate(`location.hash = '#/codes'`);
await sleep(900);
await evaluate(`document.querySelector('[data-action="gen-open"]').click()`);
await sleep(400);
await shot('admin-generate-modal');

ws.close();
