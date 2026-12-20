import './env.js';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import express from 'express';
import { router } from './routes.js';
import { router as adminRouter, ADMIN_USING_DEFAULT, ADMIN_PASSWORD } from './admin.js';
import * as store from './store.js';
import * as plans from './plans.js';
import * as accounts from './accounts.js';
import * as releases from './releases.js';
import { hasKey } from './geo.js';
import { rateLimit } from './rate-limit.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PUBLIC_DIR = path.join(__dirname, '..', 'public');
const PORT = Number(process.env.PORT || 8787);
/**
 * 默认只监听本机，由 nginx 对外做 TLS 终止。
 * 想让 Node 直接对外（旧的内测方式）时设 BIND=0.0.0.0。
 */
const BIND = (process.env.BIND || '127.0.0.1').trim();

const app = express();
app.disable('x-powered-by');
/**
 * 只信任本机反代（nginx 在 127.0.0.1）传来的 X-Forwarded-For。
 * 之前写死 true 时，任何直连客户端都能伪造 X-Forwarded-For 换一个"新 IP"，
 * 于是按 IP 计的限流和登录失败锁定全部形同虚设。
 */
app.set('trust proxy', process.env.TRUST_PROXY || 'loopback');
app.use(express.json({ limit: '64kb' }));

/**
 * 安全响应头。
 * 后台页面是同源静态页，用 CSP 禁掉一切外链，避免被塞内联脚本。
 */
app.use((req, res, next) => {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader('Permissions-Policy', 'geolocation=(), microphone=(), camera=()');
  if (req.path.startsWith('/admin')) {
    res.setHeader(
      'Content-Security-Policy',
      "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; script-src 'self'"
    );
  }
  next();
});

/**
 * 跨域：客户端是原生 App、后台是同源网页，都不需要 CORS。
 * 原来无脑放 `*` 等于允许任意网站借用户浏览器打接口，这里默认关闭。
 * 真需要跨域时用 CORS_ORIGIN=https://xxx 显式开一个来源。
 */
const CORS_ORIGIN = (process.env.CORS_ORIGIN || '').trim();
if (CORS_ORIGIN) {
  app.use((req, res, next) => {
    res.setHeader('Access-Control-Allow-Origin', CORS_ORIGIN);
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PUT, DELETE, OPTIONS');
    if (req.method === 'OPTIONS') return res.sendStatus(204);
    next();
  });
}

// 默认限流：按 IP + 路径计，防卡密爆破。
// 具体接口（geo / 登录）在各自模块里挂更严的配额。
const defaultLimit = rateLimit({
  windowMs: 60_000,
  max: 120,
  scope: 'v1',
  keyFn: (req) => `${req.ip}|${req.path}`
});

/**
 * 健康检查只回"活着"，不再带卡密数量、收入、上游预算。
 * 那些是经营数据，走 /v1/admin/stats（需登录）。
 */
app.get('/health', (_req, res) => {
  res.json({ ok: true, service: 'locator-license', uptime: Math.floor(process.uptime()) });
});

/**
 * 后台接口的兜底限流。
 * 登录接口自己有更严的 20 次/分 + 失败锁定，这里防的是「已登录后」
 * 被脚本狂刷导出 / 概览把进程拖死。120 次/分足够人工操作。
 */
const adminLimit = rateLimit({
  windowMs: 60_000,
  max: 120,
  scope: 'admin',
  keyFn: (req) => req.ip
});

app.use('/v1/admin', adminLimit, adminRouter);
app.use('/v1', defaultLimit, router);

// 管理后台静态页
app.use(
  '/admin',
  express.static(path.join(PUBLIC_DIR, 'admin'), {
    index: 'index.html',
    etag: true,
    maxAge: 0
  })
);
app.get('/', (_req, res) => res.redirect('/admin/'));

app.use((err, _req, res, _next) => {
  console.error('[error]', err);
  res.status(500).json({ ok: false, reason: 'INTERNAL', message: '服务异常' });
});

plans.init();
store.init();
accounts.init();
releases.init();

app.listen(PORT, BIND, () => {
  console.log(`[server] Locator 授权服务已启动 → ${BIND}:${PORT}`);
  console.log(`[server] 管理后台 → http://${BIND}:${PORT}/admin/`);
  console.log(`[server] 套餐接口 GET /v1/plans`);
  console.log(`[server] 地名搜索 GET /v1/geo/search?kw=xxx`);
  console.log(`[server] 安装包   GET /v1/app/latest`);
  if (!hasKey()) {
    console.warn('[server] 未配置天地图 Key，地名搜索会返回 500；可在 .env 设置 TIANDITU_KEY');
  }
  if (process.env.NODE_ENV === 'production' && !process.env.SMTP_HOST) {
    console.warn(
      '[server] 生产环境未配置 SMTP：邮箱绑定/找回会返回 503（这是安全默认，不会回显验证码）'
    );
  }
  if (process.env.ALLOW_DEV_CODE === '1') {
    console.warn('[server] ALLOW_DEV_CODE=1：验证码会直接回给请求方，任何人都能登录任意邮箱！');
  }
  if (ADMIN_USING_DEFAULT) {
    console.warn(`[server] 未设置 ADMIN_PASSWORD，本次启动使用随机后台密码：${ADMIN_PASSWORD}（重启会变化；上线前必须在 .env 设置 ADMIN_PASSWORD）`);
  }
});
