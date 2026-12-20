/**
 * 管理后台接口 /v1/admin
 *
 * 鉴权：密码换 token（HMAC 签名，12 小时有效），后续请求带
 *       Authorization: Bearer <token>
 *
 * 安全边界：这套接口能发卡、改次数、解绑设备，等同于收银台。
 * 上线前必须改 ADMIN_PASSWORD，并只走 HTTPS / 内网。
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import express, { Router } from 'express';
import * as plans from './plans.js';
import * as store from './store.js';
import * as releases from './releases.js';
import { sign, verify } from './token.js';
import { badRequest, conflict, notFound, HttpError } from './http-error.js';
import { buildRecords, resolveCode, toCsv } from './code-utils.js';
import { rateLimit } from './rate-limit.js';

// 未设置 ADMIN_PASSWORD 时随机生成（仅当次进程有效），启动日志会打印一次；生产必须在 .env 显式设置
export const ADMIN_USING_DEFAULT = !String(process.env.ADMIN_PASSWORD || '').trim();
export const ADMIN_PASSWORD = String(process.env.ADMIN_PASSWORD || '').trim()
  || crypto.randomBytes(12).toString('base64url');

/**
 * 密码指纹，写进 token 并在每次鉴权时比对。
 *
 * token 是无状态的 HMAC，没有服务端会话表，原本改密码也不会让已签发的 token 失效——
 * 密码一旦泄露，攻击者手里的 token 还能再用满 12 小时。带上指纹后，改 ADMIN_PASSWORD
 * 并重启，所有旧 token 立即失效。
 */
const PASSWORD_VERSION = crypto
  .createHash('sha256')
  .update(ADMIN_PASSWORD)
  .digest('hex')
  .slice(0, 16);

const TOKEN_TTL_MS = 12 * 60 * 60 * 1000;
const MAX_BATCH = 2000;
const MAX_BULK = 1000;

const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const AUDIT_FILE = path.join(DATA_DIR, 'audit.jsonl');

export const router = Router();

// ---------------------------------------------------------------- 鉴权

const attempts = new Map();

function loginGuard(ip) {
  const now = Date.now();
  const b = attempts.get(ip);
  if (b && now < b.reset && b.count >= 8) {
    const sec = Math.ceil((b.reset - now) / 1000);
    throw new HttpError(429, `密码错误次数过多，请 ${sec} 秒后再试`);
  }
  return () => {
    if (!b || now > b.reset) {
      attempts.set(ip, { count: 1, reset: now + 10 * 60_000 });
    } else {
      b.count += 1;
    }
  };
}

function passwordMatches(input) {
  const a = crypto.createHash('sha256').update(String(input || '')).digest();
  const b = crypto.createHash('sha256').update(ADMIN_PASSWORD).digest();
  return crypto.timingSafeEqual(a, b);
}

// 登录接口自身也压频率：密码错误计数之外再挡一层，避免被当成爆破入口刷
const loginLimit = rateLimit({ windowMs: 60_000, max: 20, scope: 'admin:login' });

router.post('/login', loginLimit, (req, res, next) => {
  try {
    const fail = loginGuard(req.ip);
    const { password } = req.body || {};
    if (!passwordMatches(password)) {
      fail();
      throw new HttpError(401, '密码不正确');
    }
    attempts.delete(req.ip);
    const now = Date.now();
    res.json({
      ok: true,
      token: sign({ a: 1, v: PASSWORD_VERSION, e: now + TOKEN_TTL_MS }),
      expireAt: now + TOKEN_TTL_MS,
      usingDefaultPassword: ADMIN_USING_DEFAULT
    });
  } catch (e) {
    next(e);
  }
});

function auth(req, _res, next) {
  const header = String(req.headers.authorization || '');
  const raw = header.startsWith('Bearer ') ? header.slice(7) : req.headers['x-admin-token'];
  const payload = verify(raw);
  if (!payload || payload.a !== 1 || payload.v !== PASSWORD_VERSION) {
    const err = new HttpError(401, '登录已失效，请重新登录');
    return next(err);
  }
  return next();
}

router.use(auth);

router.get('/me', (_req, res) => {
  res.json({ ok: true, usingDefaultPassword: ADMIN_USING_DEFAULT });
});

// ---------------------------------------------------------------- 审计日志

function audit(req, action, target, detail = '') {
  try {
    if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });
    const line = JSON.stringify({
      t: Date.now(),
      action,
      target,
      detail: String(detail).slice(0, 300),
      ip: String(req.ip || '').replace(/^::ffff:/, '')
    });
    fs.appendFileSync(AUDIT_FILE, `${line}\n`, 'utf8');
  } catch (e) {
    console.error('[audit] 写入失败', e.message);
  }
}

router.get('/audit', (req, res) => {
  const limit = Math.min(Math.max(Number(req.query.limit) || 60, 1), 300);
  let items = [];
  if (fs.existsSync(AUDIT_FILE)) {
    const lines = fs.readFileSync(AUDIT_FILE, 'utf8').split('\n').filter(Boolean);
    items = lines
      .slice(-limit)
      .map((l) => {
        try {
          return JSON.parse(l);
        } catch {
          return null;
        }
      })
      .filter(Boolean)
      .reverse();
  }
  res.json({ ok: true, items });
});

// ---------------------------------------------------------------- 概览

router.get('/stats', (_req, res) => {
  const breakdown = store.planBreakdown();
  const byId = new Map(breakdown.map((b) => [b.planId, b]));
  const planList = plans.all().map((p) => {
    const b = byId.get(p.id);
    return {
      ...p,
      codes: b ? b.codes : 0,
      unused: b ? b.unused : 0,
      activated: b ? b.activated : 0,
      usedTimes: b ? b.usedTimes : 0,
      unitPrice: p.total ? Math.round((p.price / p.total) * 1000) / 1000 : 0
    };
  });

  res.json({
    ok: true,
    totals: store.stats(),
    today: store.todayCounts(),
    trend: store.dailyTrend(7),
    plans: planList,
    breakdown,
    expiring: store.expiringSoon(7, 8),
    usingDefaultPassword: ADMIN_USING_DEFAULT
  });
});

// ---------------------------------------------------------------- 套餐

router.get('/plans', (_req, res) => {
  const breakdown = store.planBreakdown();
  const byId = new Map(breakdown.map((b) => [b.planId, b]));
  res.json({
    ok: true,
    plans: plans.all().map((p) => {
      const b = byId.get(p.id);
      return {
        ...p,
        codes: b ? b.codes : 0,
        activated: b ? b.activated : 0,
        unitPrice: p.total ? Math.round((p.price / p.total) * 1000) / 1000 : 0
      };
    })
  });
});

router.post('/plans', (req, res, next) => {
  try {
    const plan = plans.create(req.body || {});
    audit(req, '创建套餐', plan.id, `${plan.name} ¥${plan.price} / ${plan.total} 次 / ${plan.days} 天`);
    res.status(201).json({ ok: true, plan });
  } catch (e) {
    next(e);
  }
});

router.put('/plans/:id', (req, res, next) => {
  try {
    const before = plans.get(req.params.id);
    if (!before) throw notFound('套餐不存在');
    const plan = plans.update(req.params.id, req.body || {});
    const namePart = before.name === plan.name ? plan.name : `${before.name} → ${plan.name}`;
    audit(req, '修改套餐', plan.id, `${namePart} ¥${plan.price} / ${plan.total} 次 / ${plan.days} 天`);
    res.json({ ok: true, plan });
  } catch (e) {
    next(e);
  }
});

router.delete('/plans/:id', (req, res, next) => {
  try {
    const plan = plans.get(req.params.id);
    if (!plan) throw notFound('套餐不存在');
    const used = store.planBreakdown().find((b) => b.planId === plan.id);
    if (used && used.codes > 0) {
      throw conflict(`该套餐下还有 ${used.codes} 张卡密，无法删除。可改为「停用」，已有卡密仍可正常使用。`, {
        codes: used.codes
      });
    }
    plans.remove(plan.id);
    audit(req, '删除套餐', plan.id, plan.name);
    res.json({ ok: true });
  } catch (e) {
    next(e);
  }
});

router.post('/plans/reorder', (req, res, next) => {
  try {
    const ids = Array.isArray(req.body?.ids) ? req.body.ids : null;
    if (!ids) throw badRequest('缺少排序列表');
    const list = plans.reorder(ids);
    audit(req, '调整套餐顺序', 'plans', ids.join(','));
    res.json({ ok: true, plans: list });
  } catch (e) {
    next(e);
  }
});

// ---------------------------------------------------------------- 卡密

router.get('/codes', (req, res) => {
  const result = store.query({
    q: req.query.q,
    planId: req.query.planId,
    status: req.query.status,
    batchId: req.query.batchId,
    page: req.query.page,
    size: req.query.size
  });
  res.json({ ok: true, ...result });
});

router.get('/codes/export', (req, res) => {
  const items = store.queryAll({
    q: req.query.q,
    planId: req.query.planId,
    status: req.query.status,
    batchId: req.query.batchId
  });
  const stamp = new Date().toISOString().slice(0, 10);
  res.setHeader('Content-Type', 'text/csv; charset=utf-8');
  res.setHeader('Content-Disposition', `attachment; filename="locator-codes-${stamp}.csv"`);
  res.send(toCsv(items));
});

function batchIdOf(planId) {
  const d = new Date();
  const p = (n) => String(n).padStart(2, '0');
  const stamp = `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}`;
  const tail = Math.random().toString(36).slice(2, 4).toUpperCase();
  return `${stamp}-${planId}-${tail}`;
}

router.post('/codes', (req, res, next) => {
  try {
    const { planId, count, note } = req.body || {};
    const plan = plans.get(String(planId || ''));
    if (!plan) throw badRequest('请选择套餐');
    if (plan.active === false) throw badRequest('该套餐已停用，请先启用或换一个套餐');

    const n = Number(count);
    if (!Number.isInteger(n) || n < 1 || n > MAX_BATCH) {
      throw badRequest(`生成数量需为 1–${MAX_BATCH} 的整数`);
    }

    const batchId = batchIdOf(plan.id);
    const records = buildRecords(plan, n, { note: note || '', batchId });
    const created = store.bulkCreate(records);
    audit(req, '生成卡密', batchId, `${plan.name} × ${created} 张`);

    res.status(201).json({
      ok: true,
      batchId,
      created,
      plan: {
        id: plan.id,
        name: plan.name,
        price: plan.price,
        total: plan.total,
        days: plan.days
      },
      codes: records.map((r) => r.code)
    });
  } catch (e) {
    next(e);
  }
});

// 卡密生成即交易凭证：不提供改次数 / 改到期 / 改备注 / 禁用启用。
// 唯一允许的「修改」是解绑设备——它不动次数和期限，只是给用户换机留一个口子。
// 其余调整只能删除后重新生成，避免后台一改，用户端的账就对不上。

// 解绑：清掉绑定设备并把换绑次数归零，用户可以在新设备重新激活
router.post('/codes/:code/unbind', (req, res, next) => {
  try {
    const record = resolveCode(req.params.code);
    if (!record) throw notFound('卡密不存在');
    if (!record.deviceId) throw badRequest('这张卡密还没有绑定设备');
    const before = record.deviceId;
    record.deviceId = null;
    record.rebindCount = 0;
    record.lastSession = null;
    store.update(record);
    audit(req, '解绑设备', record.code, before);
    res.json({ ok: true });
  } catch (e) {
    next(e);
  }
});

router.delete('/codes/:code', (req, res, next) => {
  try {
    const record = resolveCode(req.params.code);
    if (!record) throw notFound('卡密不存在');
    store.remove(record.code);
    audit(req, '删除卡密', record.code, record.planName || record.planId);
    res.json({ ok: true });
  } catch (e) {
    next(e);
  }
});

router.post('/codes/bulk', (req, res, next) => {
  try {
    const { codes } = req.body || {};
    const action = req.body?.action || 'delete';
    if (!Array.isArray(codes) || !codes.length) throw badRequest('请先勾选卡密');
    if (codes.length > MAX_BULK) throw badRequest(`单次最多处理 ${MAX_BULK} 条`);
    if (action !== 'delete') throw badRequest('卡密不支持批量修改，只能批量删除');

    const codes_ = [];
    for (const raw of codes) {
      const record = resolveCode(raw);
      if (record) codes_.push(record);
    }

    const affected = store.removeMany(codes_.map((r) => r.code));
    audit(req, '批量删除', 'codes', `${affected} 条`);
    res.json({ ok: true, affected });
  } catch (e) {
    next(e);
  }
});

router.get('/batches', (_req, res) => {
  res.json({ ok: true, batches: store.batches() });
});

// ---------------------------------------------------------------- 错误兜底

// ---------------------------------------------------------------- 安装包版本

const MAX_APK = 200 * 1024 * 1024;

router.get('/releases', (_req, res) => {
  res.json({
    ok: true,
    releases: releases.list(),
    totalSize: releases.totalSize()
  });
});

/**
 * 上传 APK。
 *
 * 用二进制 body 而不是 multipart：项目没装 multer，而这里只需要传一个文件，
 * 版本信息放 query 就够了，少一个依赖少一处解析风险。
 *
 * POST /v1/admin/releases?name=0.8.0&code=16&notes=xxx
 * body: APK 原始字节，Content-Type: application/octet-stream
 */
router.post(
  '/releases',
  express.raw({ type: 'application/octet-stream', limit: MAX_APK }),
  (req, res, next) => {
    try {
      const name = String(req.query.name || '').trim();
      const code = Number(req.query.code || 0);
      const notes = String(req.query.notes || '').trim();
      const buf = req.body;

      if (!name) throw badRequest('请填写版本号，例如 0.8.0');
      if (!Number.isFinite(code) || code <= 0) throw badRequest('请填写版本号数字（versionCode）');
      if (!Buffer.isBuffer(buf) || buf.length === 0) throw badRequest('没有收到安装包内容');
      // APK 本质是 zip，头两字节必为 PK。先挡掉传错文件的情况
      if (buf.length < 4 || buf[0] !== 0x50 || buf[1] !== 0x4b) {
        throw badRequest('这个文件不是有效的 APK');
      }

      const dup = releases.list().find((r) => r.versionCode === code);
      if (dup) throw conflict(`versionCode ${code} 已存在（${dup.versionName}），换个数字再传`);

      const item = releases.add({
        versionName: name,
        versionCode: code,
        notes,
        buffer: buf
      });
      audit(req, 'release.upload', item.versionName, `${item.id} ${item.size} bytes`);
      res.json({ ok: true, release: item });
    } catch (e) {
      next(e);
    }
  }
);

router.delete('/releases/:id', (req, res, next) => {
  try {
    const item = releases.remove(req.params.id);
    if (!item) throw notFound('版本不存在或已被删除');
    audit(req, 'release.delete', item.versionName, item.id);
    res.json({ ok: true });
  } catch (e) {
    next(e);
  }
});

router.use((err, _req, res, _next) => {
  if (err instanceof HttpError) {
    return res.status(err.status).json({ ok: false, message: err.message, ...err.extra });
  }
  console.error('[admin]', err);
  return res.status(500).json({ ok: false, message: '服务异常，请查看服务端日志' });
});
