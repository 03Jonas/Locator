/**
 * 局部截图：连上已开 --remote-debugging-port 的浏览器，按 CSS 选择器截取元素。
 *
 * 用法：
 *   node design/shot-clip.mjs "#/codes" ".table-wrap" design/shots/codes-table.png
 */
import fs from 'node:fs';
import path from 'node:path';

const CDP = process.env.CDP || 'http://127.0.0.1:9333';
const BASE = process.env.ADMIN_BASE || 'http://127.0.0.1:8787';
const [hash, selector, out] = process.argv.slice(2);

if (!hash || !selector || !out) {
  console.error('用法: node design/shot-clip.mjs <hash> <selector> <output.png>');
  process.exit(1);
}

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

await new Promise((r) => ws.addEventListener('open', r, { once: true }));

function send(method, params = {}, sessionId) {
  return new Promise((resolve, reject) => {
    const id = ++seq;
    pending.set(id, { resolve, reject });
    ws.send(JSON.stringify({ id, method, params, ...(sessionId ? { sessionId } : {}) }));
  });
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

const login = await fetch(`${BASE}/v1/admin/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ password: process.env.ADMIN_PASSWORD || '<removed-default-pwd>' })
}).then((r) => r.json());

const { targetId } = await send('Target.createTarget', { url: 'about:blank' });
const { sessionId } = await send('Target.attachToTarget', { targetId, flatten: true });
await send('Page.enable', {}, sessionId);
await send('Runtime.enable', {}, sessionId);
await send(
  'Emulation.setDeviceMetricsOverride',
  {
    width: Number(process.env.W || 1560),
    height: Number(process.env.H || 1020),
    deviceScaleFactor: 2,
    mobile: false
  },
  sessionId
);

await send('Page.navigate', { url: `${BASE}/admin/` }, sessionId);
await sleep(700);
await send(
  'Runtime.evaluate',
  {
    expression: `localStorage.setItem('locator.admin.token', ${JSON.stringify(login.token)}); location.href = ${JSON.stringify(`${BASE}/admin/`)} + '?r=' + Date.now() + ${JSON.stringify(hash)};`
  },
  sessionId
);
await sleep(2000);

const { result } = await send(
  'Runtime.evaluate',
  {
    expression: `(() => { const el = document.querySelector(${JSON.stringify(selector)}); if (!el) return null; const r = el.getBoundingClientRect(); return JSON.stringify({ x: r.x, y: r.y, width: r.width, height: r.height }); })()`,
    returnByValue: true
  },
  sessionId
);

if (!result.value) {
  const info = await send(
    'Runtime.evaluate',
    {
      expression: `JSON.stringify({ href: location.href, text: document.body.innerText.slice(0, 300), appHidden: document.getElementById('app').classList.contains('hidden') })`,
      returnByValue: true
    },
    sessionId
  );
  console.error('找不到元素:', selector);
  console.error(info.result.value);
  process.exit(1);
}

const rect = JSON.parse(result.value);
const { data } = await send(
  'Page.captureScreenshot',
  {
    format: 'png',
    clip: { x: rect.x, y: rect.y, width: rect.width, height: rect.height, scale: 2 }
  },
  sessionId
);

fs.mkdirSync(path.dirname(out), { recursive: true });
fs.writeFileSync(out, Buffer.from(data, 'base64'));
console.log(`saved ${out} (${Math.round(rect.width)}x${Math.round(rect.height)})`);
ws.close();
