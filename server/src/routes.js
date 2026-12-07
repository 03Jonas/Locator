import fs from 'node:fs';
import { Router } from 'express';
import { TOKEN_TTL_MS, SESSION_REUSE_MS, MAX_REBIND, MAX_USAGE_IDS } from './config.js';
import * as plans from './plans.js';
import * as store from './store.js';
import * as geo from './geo.js';
import { sign, verify } from './token.js';
import { resolveCode } from './code-utils.js';
import { rateLimit } from './rate-limit.js';
import { HttpError } from './http-error.js';
import * as accounts from './accounts.js';
import * as releases from './releases.js';

export const router = Router();

const DAY = 24 * 60 * 60 * 1000;

function remainingOf(record) {
  return Math.max(0, record.total - record.used);
}

function isExpired(record) {
  return record.activatedAt != null && record.expireAt != null && Date.now() > record.expireAt;
}

function fail(res, status, reason, message, extra = {}) {
  return res.status(status).json({ ok: false, reason, message, ...extra });
}

/**
 * 地名接口的成本保护。
 *
 * 搜索会随输入逐字触发，给得宽一点；反查和正向编码调用频次低但同样烧配额，
 * 收得紧一些。三个接口各自独立计数，互不影响。
 */
const geoSearchLimit = rateLimit({ windowMs: 60_000, max: 40, scope: 'geo:search' });
const geoReverseLimit = rateLimit({ windowMs: 60_000, max: 60, scope: 'geo:reverse' });
const geoGeocodeLimit = rateLimit({ windowMs: 60_000, max: 30, scope: 'geo:geocode' });

/** 上游预算耗尽和上游报错要分开，客户端对 503 才该退避重试 */
function upstreamFail(res, e, message) {
  if (e && e.code === 'BUDGET_EXCEEDED') {
    return res.status(503).json({
      ok: false,
      reason: 'UPSTREAM_BUDGET',
      message: '地名服务繁忙，请稍后再试'
    });
  }
  return res.status(502).json({
    ok: false,
    reason: 'UPSTREAM_ERROR',
    message,
    detail: String(e.message || e)
  });
}

/**
 * 设备信息只留对排查有用的几项，全部截断长度防止脏数据撑爆 licenses.json。
 * 客户端可以不传（老版本 App），此时保留上一次记录不动。
 */
function normalizeDevice(device) {
  if (!device || typeof device !== 'object') return null;
  const pick = (k, max = 60) => {
    const v = String(device[k] ?? '').trim();
    return v ? v.slice(0, max) : '';
  };
  const out = {
    brand: pick('brand', 32),
    model: pick('model', 48),
    os: pick('os', 40),
    app: pick('app', 24)
  };
  if (!out.brand && !out.model && !out.os && !out.app) return null;
  return out;
}

/**
 * 客户端展示用套餐结构。
 * 次数优先用卡密自身的快照，保证老卡密升级套餐后仍显示真实额度。
 */
function planView(plan, record) {
  return {
    id: plan ? plan.id : record?.planId,
    name: plan ? plan.name : record?.planName || '已下架套餐',
    price: plan ? plan.price : record?.price ?? 0,
    total: record ? record.total : plan.total,
    days: record ? record.days ?? plan.days : plan.days,
    tagline: plan ? plan.tagline : '',
    highlight: plan ? plan.highlight : false
  };
}

// ---------------------------------------------------------------- 套餐列表

router.get('/plans', (_req, res) => {
  res.json({
    ok: true,
    plans: plans.listActive().map((p) => planView(p, null))
  });
});

// ---------------------------------------------------------------- 激活

router.post('/activate', (req, res) => {
  const { code, deviceId, device, accountToken } = req.body || {};
  if (!code || !deviceId) {
    return fail(res, 400, 'BAD_REQUEST', '缺少卡密或设备标识');
  }

  const record = resolveCode(code);
  if (!record) return fail(res, 404, 'CODE_NOT_FOUND', '卡密不存在，请检查是否输入有误');
  if (record.status === 'disabled') {
    return fail(res, 403, 'CODE_DISABLED', '该卡密已被封禁');
  }

  const plan = plans.get(record.planId);
  const days = record.days ?? plan?.days;
  if (!days) return fail(res, 500, 'PLAN_MISSING', '套餐配置缺失，请联系客服');

  /**
   * 账号只影响一件事：换设备时算不算「换绑」。
   * 带上匹配的账号 token，说明是同一个人在用，直接放行且不消耗次数；
   * 不带就只能走设备绑定的老路。
   */
  const acct = accountToken ? accounts.readToken(accountToken) : null;
  const sameAccount = !!(record.accountId && acct && acct.a === record.accountId);

  // 额度已经挂到账号上，就不允许匿名设备把它领走
  if (record.accountId && !sameAccount) {
    return fail(res, 409, 'ACCOUNT_REQUIRED', '这张卡密已绑定邮箱，请先用该邮箱登录再激活');
  }

  // 已经绑定其他设备
  if (record.deviceId && record.deviceId !== deviceId) {
    if (!sameAccount && (record.rebindCount || 0) >= MAX_REBIND) {
      return fail(res, 409, 'DEVICE_BOUND', '该卡密已绑定其他设备且换绑次数已用完，请联系客服');
    }
  }

  const now = Date.now();
  const firstActivation = record.activatedAt == null;

  if (firstActivation) {
    record.activatedAt = now;
    record.expireAt = now + days * DAY;
    record.deviceId = deviceId;
    record.status = 'active';
  } else if (record.deviceId !== deviceId) {
    // 自助换绑
    record.deviceId = deviceId;
    // 同一账号换设备不算换绑，这正是绑定邮箱买到的便利
    if (!sameAccount) record.rebindCount = (record.rebindCount || 0) + 1;
    record.lastSession = null;
  }

  if (isExpired(record)) {
    store.update(record);
    return fail(res, 410, 'EXPIRED', '该卡密已过期', {
      expireAt: record.expireAt
    });
  }

  if (remainingOf(record) <= 0) {
    store.update(record);
    return fail(res, 402, 'NO_QUOTA', '次数已用完', {
      total: record.total,
      remaining: 0
    });
  }

  // 激活时就把机型和系统记下来，后台在用户第一次使用前就能看到是哪台机器
  const info = normalizeDevice(device);
  if (info) record.deviceInfo = info;
  record.lastSeenAt = now;
  record.lastActivateAt = now;

  store.update(record);
  if (firstActivation) store.recordEvent('activate', record);

  const token = sign({
    c: record.code,
    d: deviceId,
    e: now + TOKEN_TTL_MS
  });

  res.json({
    ok: true,
    token,
    plan: planView(plan, record),
    total: record.total,
    used: record.used || 0,
    remaining: remainingOf(record),
    expireAt: record.expireAt,
    rebindCount: record.rebindCount || 0,
    accountEmail: record.accountEmail || null,
    serverTime: now
  });
});

// ---------------------------------------------------------------- 可选账号
//
// 卡密不依赖账号就能用；账号是「把额度从设备挪到人身上」的可选动作。
// 只有绑了邮箱的卡密，换设备时才能免掉换绑次数。

const authCodeLimit = rateLimit({ windowMs: 60_000, max: 5, scope: 'auth:code' });
const authVerifyLimit = rateLimit({ windowMs: 60_000, max: 10, scope: 'auth:verify' });

/** 发验证码：写得宽松一点，失败原因交给 accounts 给出具体中文提示 */
router.post('/auth/send-code', authCodeLimit, async (req, res) => {
  try {
    const r = await accounts.sendCode(req.body?.email);
    res.json({ ok: true, ...r });
  } catch (e) {
    const status = e instanceof Error && e.status ? e.status : 500;
    res.status(status).json({
      ok: false,
      reason: 'SEND_CODE_FAILED',
      message: e.message || '验证码发送失败'
    });
  }
});

/** 校验验证码，换账号 token。首次验证即建账号，没有单独注册步骤 */
router.post('/auth/verify', authVerifyLimit, (req, res) => {
  try {
    const account = accounts.verifyCode(req.body?.email, req.body?.code);
    res.json({
      ok: true,
      accountToken: accounts.issueToken(account),
      email: account.email
    });
  } catch (e) {
    const status = e instanceof Error && e.status ? e.status : 500;
    res.status(status).json({
      ok: false,
      reason: 'VERIFY_FAILED',
      message: e.message || '验证失败'
    });
  }
});

/** 把当前卡密绑到邮箱账号上 */
router.post('/account/bind', (req, res, next) => {
  try {
    const { token, accountToken } = req.body || {};
    const payload = verify(token);
    if (!payload) throw new HttpError(401, '登录状态已失效，请重新激活');

    const acct = accounts.readToken(accountToken);
    if (!acct) throw new HttpError(401, '邮箱验证已失效，请重新获取验证码');
    const account = accounts.getById(acct.a);
    if (!account) throw new HttpError(401, '账号不存在，请重新验证邮箱');

    const record = store.get(payload.c);
    if (!record) throw new HttpError(404, '卡密不存在');
    // 必须是当前设备持有的卡密，防止拿别人的旧 token 来绑
    if (record.deviceId && record.deviceId !== payload.d) {
      throw new HttpError(409, '该卡密已绑定其他设备，请先在当前设备重新激活');
    }
    if (record.accountId && record.accountId !== account.id) {
      throw new HttpError(409, '这张卡密已绑定其他邮箱，请联系客服');
    }

    record.accountId = account.id;
    record.accountEmail = account.email;
    record.accountBoundAt = Date.now();
    store.update(record);
    store.recordEvent('account_bind', record, { account: account.id });

    res.json({ ok: true, email: account.email });
  } catch (e) {
    next(e);
  }
});

/**
 * 用邮箱在新设备找回额度。
 * 这里更新 deviceId 但不计换绑次数——绑邮箱买到的就是这个。
 */
router.post('/account/restore', (req, res, next) => {
  try {
    const { accountToken, deviceId, device } = req.body || {};
    const acct = accounts.readToken(accountToken);
    if (!acct) throw new HttpError(401, '邮箱登录已失效，请重新获取验证码');

    const account = accounts.getById(acct.a);
    if (!account) throw new HttpError(401, '账号不存在，请重新验证邮箱');
    if (!deviceId) throw new HttpError(400, '缺少设备标识');

    const usable = store
      .findByAccount(account.id)
      .filter((r) => r.status !== 'disabled')
      .filter((r) => !isExpired(r))
      .filter((r) => remainingOf(r) > 0);

    if (!usable.length) {
      throw new HttpError(404, '这个邮箱下没有可用的卡密');
    }

    const record = usable[0];
    const now = Date.now();
    record.deviceId = deviceId;
    record.lastSession = null;
    record.lastSeenAt = now;
    const info = normalizeDevice(device);
    if (info) record.deviceInfo = info;
    store.update(record);
    store.recordEvent('account_restore', record, { account: account.id });

    const plan = plans.get(record.planId);
    res.json({
      ok: true,
      token: sign({ c: record.code, d: deviceId, e: now + TOKEN_TTL_MS }),
      code: record.code,
      email: account.email,
      plan: planView(plan, record),
      total: record.total,
      used: record.used || 0,
      remaining: remainingOf(record),
      expireAt: record.expireAt,
      accountEmail: record.accountEmail || null,
      serverTime: now
    });
  } catch (e) {
    next(e);
  }
});

// ---------------------------------------------------------------- 核销一次（旧接口）
//
// 0.4.0 起客户端改成「本地扣次 + 异步 /sync 补报」，不再走这里。
// 保留是为了让还没升级的旧版 App 继续可用；新逻辑不要往这里加。
router.post('/consume', (req, res) => {
  const { token, deviceId, sessionId, device } = req.body || {};
  const payload = verify(token);
  if (!payload) return fail(res, 401, 'TOKEN_INVALID', '登录状态已失效，请重新激活');
  if (!deviceId || payload.d !== deviceId) {
    return fail(res, 409, 'DEVICE_MISMATCH', '设备不一致，请重新激活');
  }

  const record = store.get(payload.c);
  if (!record) return fail(res, 404, 'CODE_NOT_FOUND', '卡密不存在');
  if (record.status === 'disabled') return fail(res, 403, 'CODE_DISABLED', '该卡密已被封禁');
  // 卡密已被换绑到其他设备时，旧设备的 token 必须立即失效
  if (record.deviceId && record.deviceId !== deviceId) {
    return fail(res, 409, 'DEVICE_MISMATCH', '该卡密已绑定其他设备，请重新激活');
  }
  if (isExpired(record)) {
    return fail(res, 410, 'EXPIRED', '该卡密已过期', { expireAt: record.expireAt });
  }
  if (remainingOf(record) <= 0) {
    return fail(res, 402, 'NO_QUOTA', '次数已用完', {
      total: record.total,
      remaining: 0
    });
  }

  const now = Date.now();

  // 同一会话 30 分钟内重开，不重复扣次
  if (
    sessionId &&
    record.lastSession === sessionId &&
    record.lastConsumeAt &&
    now - record.lastConsumeAt < SESSION_REUSE_MS
  ) {
    record.lastConsumeAt = now;
    store.update(record);
    return res.json({
      ok: true,
      charged: false,
      total: record.total,
      remaining: remainingOf(record),
      expireAt: record.expireAt
    });
  }

  record.used += 1;
  record.lastSession = sessionId || null;
  record.lastConsumeAt = now;
  record.lastSeenAt = now;
  const info = normalizeDevice(device);
  if (info) record.deviceInfo = info;
  store.update(record);
  store.recordEvent('consume', record);

  res.json({
    ok: true,
    charged: true,
    total: record.total,
    remaining: remainingOf(record),
    expireAt: record.expireAt
  });
});

// ---------------------------------------------------------------- 使用上报（离线补报）

/**
 * 客户端是「先扣后报」：本地扣完立刻放行，再异步把这批 usage 推过来。
 * 所以这个接口必须幂等——同一个 usageId 推 N 次只算一次。
 *
 * 这里不做严格的时间/顺序校验，只做身份和去重：
 * 用户确实在离线时用了，联网后如实记账即可。过期和超额都不拒绝，
 * 否则客户端会一直重试，反而把队列堵住。
 */
router.post('/sync', (req, res) => {
  const { token, deviceId, usages, device } = req.body || {};
  const payload = verify(token);
  if (!payload) return fail(res, 401, 'TOKEN_INVALID', '登录状态已失效，请重新激活');
  if (!deviceId || payload.d !== deviceId) {
    return fail(res, 409, 'DEVICE_MISMATCH', '设备不一致，请重新激活');
  }

  const record = store.get(payload.c);
  if (!record) return fail(res, 404, 'CODE_NOT_FOUND', '卡密不存在');
  if (record.status === 'disabled') return fail(res, 403, 'CODE_DISABLED', '该卡密已被封禁');
  if (record.deviceId && record.deviceId !== deviceId) {
    return fail(res, 409, 'DEVICE_MISMATCH', '该卡密已绑定其他设备，请重新激活');
  }

  /**
   * 过期后一律不再接受补报。
   *
   * 客户端的过期判断用的是本地时钟，把系统时间调回激活期内就能继续「先扣后报」，
   * 这里的 410 是唯一能挡住它的地方：客户端收到 expired 会清空队列并把本地额度归零。
   */
  if (isExpired(record)) {
    record.lastSeenAt = Date.now();
    store.update(record);
    return res.status(410).json({
      ok: false,
      reason: 'EXPIRED',
      message: '该卡密已过期',
      expired: true,
      accepted: 0,
      acceptedIds: [],
      used: record.used || 0,
      total: record.total,
      remaining: 0,
      expireAt: record.expireAt,
      serverTime: Date.now()
    });
  }

  const seen = new Set(Array.isArray(record.processedUsage) ? record.processedUsage : []);
  const acceptedIds = [];
  for (const u of Array.isArray(usages) ? usages : []) {
    const id = String(u?.id || '').trim();
    // 空 id 没法去重，直接丢弃，避免重试时重复扣次
    if (!id || id.length > 64) continue;
    if (seen.has(id)) continue;
    seen.add(id);
    acceptedIds.push(id);
  }

  const now = Date.now();
  record.used = (record.used || 0) + acceptedIds.length;
  record.processedUsage = Array.from(seen).slice(-MAX_USAGE_IDS);
  record.lastSeenAt = now;
  record.lastSyncAt = now;
  const info = normalizeDevice(device);
  if (info) record.deviceInfo = info;

  store.update(record);
  if (acceptedIds.length > 0) {
    store.recordEvent('consume', record, { count: acceptedIds.length, source: 'sync' });
  }

  res.json({
    ok: true,
    accepted: acceptedIds.length,
    acceptedIds,
    used: record.used,
    total: record.total,
    remaining: remainingOf(record),
    expireAt: record.expireAt,
    expired: isExpired(record),
    serverTime: now
  });
});

// ---------------------------------------------------------------- 配额查询

/**
 * token 只从 Authorization 头或 POST body 取，不再读 query。
 *
 * 原先是 GET /quota?token=xxx：token 有效期 7 天，会被 nginx access log、各级代理、
 * 浏览器历史原样记下来，等于把卡密凭证长期摊在日志里。GET 路由保留只为给老客户端
 * 一个明确的 401，不再接受 query 里的 token。
 */
function quotaToken(req) {
  const header = String(req.headers.authorization || '');
  if (header.startsWith('Bearer ')) return header.slice(7).trim();
  const fromBody = req.body && typeof req.body.token === 'string' ? req.body.token.trim() : '';
  return fromBody;
}

function quotaHandler(req, res) {
  const payload = verify(quotaToken(req));
  if (!payload) return fail(res, 401, 'TOKEN_INVALID', '登录状态已失效，请重新激活');

  const record = store.get(payload.c);
  if (!record) return fail(res, 404, 'CODE_NOT_FOUND', '卡密不存在');

  const plan = plans.get(record.planId);
  res.json({
    ok: true,
    plan: plan ? planView(plan, record) : null,
    total: record.total,
    // used 是服务端视角已确认的次数，客户端拿它和本地计数对账
    used: record.used || 0,
    remaining: remainingOf(record),
    expireAt: record.expireAt,
    expired: isExpired(record),
    accountEmail: record.accountEmail || null,
    serverTime: Date.now()
  });
}

router.post('/quota', quotaHandler);
router.get('/quota', quotaHandler);

// ---------------------------------------------------------------- 地名搜索

// 搜索不需要卡密：没激活的用户也应该能先找地方看看值不值得买。
// 真正的成本控制在地图瓦片那一侧，这里只做缓存和频率保护。

// ---------------------------------------------------------------- 安装包下载

/**
 * 客户端启动时查更新用。
 * ?current=<versionCode> 传当前版本，返回 hasUpdate 判断，客户端不用自己比数字。
 */
router.get('/app/latest', (req, res) => {
  const item = releases.latest();
  if (!item) {
    return res.json({ ok: false, reason: 'NO_RELEASE', message: '还没有发布任何版本' });
  }
  const current = Number(req.query.current || 0);
  res.json({
    ok: true,
    release: {
      id: item.id,
      versionName: item.versionName,
      versionCode: item.versionCode,
      notes: item.notes,
      size: item.size,
      sha256: item.sha256,
      createdAt: item.createdAt,
      url: `${publicBase(req)}/v1/app/download/${item.id}`
    },
    hasUpdate: item.versionCode > current
  });
});

/** 直接下载。给浏览器和手机浏览器用，不需要鉴权 */
router.get('/app/download/:id', (req, res, next) => {
  const item = releases.find(req.params.id);
  if (!item) return next(new HttpError(404, '安装包不存在或已下架'));
  const file = releases.filePath(item);
  if (!fs.existsSync(file)) return next(new HttpError(404, '安装包文件已丢失'));
  res.setHeader('Content-Type', 'application/vnd.android.package-archive');
  res.setHeader(
    'Content-Disposition',
    `attachment; filename="locator-${item.versionName}.apk"`
  );
  res.setHeader('Content-Length', item.size);
  res.setHeader('Cache-Control', 'public, max-age=600');
  return res.sendFile(file);
});

/** 后台/反代后面的真实对外地址 */
function publicBase(req) {
  const proto = req.headers['x-forwarded-proto'] || req.protocol || 'http';
  const host = req.headers['x-forwarded-host'] || req.get('host');
  return `${proto}://${host}`;
}

router.get('/geo/search', geoSearchLimit, async (req, res) => {
  const kw = String(req.query.kw || '').trim();
  if (!kw) return fail(res, 400, 'BAD_REQUEST', '请输入要搜索的地点');
  if (kw.length > 40) return fail(res, 400, 'BAD_REQUEST', '关键词过长');
  if (!geo.hasKey()) return fail(res, 500, 'NO_MAP_KEY', '服务端未配置天地图 Key');

  try {
    const data = await geo.search({
      kw,
      level: req.query.level,
      bound: req.query.bound,
      start: req.query.start,
      count: req.query.count
    });
    res.json({ ok: true, ...data });
  } catch (e) {
    upstreamFail(res, e, '地名服务暂时不可用，请稍后再试');
  }
});

router.get('/geo/reverse', geoReverseLimit, async (req, res) => {
  const lon = Number(req.query.lon);
  const lat = Number(req.query.lat);
  if (!Number.isFinite(lon) || !Number.isFinite(lat)) {
    return fail(res, 400, 'BAD_REQUEST', '缺少有效坐标');
  }
  if (!geo.hasKey()) return fail(res, 500, 'NO_MAP_KEY', '服务端未配置天地图 Key');

  try {
    const data = await geo.reverse({ lon, lat });
    res.json({ ok: true, ...data });
  } catch (e) {
    upstreamFail(res, e, '地址解析暂时不可用');
  }
});

/** 正向地理编码：给 IP 粗定位拿到的城市名换一个坐标 */
router.get('/geo/geocode', geoGeocodeLimit, async (req, res) => {
  const kw = String(req.query.kw || '').trim();
  if (!kw) return fail(res, 400, 'BAD_REQUEST', '缺少地名');
  if (kw.length > 40) return fail(res, 400, 'BAD_REQUEST', '地名过长');
  if (!geo.hasKey()) return fail(res, 500, 'NO_MAP_KEY', '服务端未配置天地图 Key');

  try {
    const data = await geo.geocode({ kw });
    res.json({ ok: true, ...data });
  } catch (e) {
    upstreamFail(res, e, '地名解析暂时不可用');
  }
});

// ---------------------------------------------------------------- 错误兜底
//
// 带 next(e) 的接口（账号绑定/找回）依赖这里转成可读响应，
// 否则会落到 index.js 的全局 500，把 401/409 这类语义丢掉。
router.use((err, _req, res, _next) => {
  if (err instanceof HttpError) {
    return res.status(err.status).json({
      ok: false,
      reason: 'ERROR',
      message: err.message,
      ...err.extra
    });
  }
  console.error('[v1] 未处理异常', err);
  return res.status(500).json({ ok: false, reason: 'INTERNAL', message: '服务异常' });
});
