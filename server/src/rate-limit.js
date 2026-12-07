/**
 * 限流（进程内）
 *
 * 单进程部署够用；以后要多实例，把 buckets 换成 Redis 即可，接口不用改。
 *
 * 两层保护：
 * 1. rateLimit  —— 按 IP + 接口维度限制，防单个客户端刷
 * 2. takeBudget —— 全局上游预算，不区分来源，防第三方 Key 的总配额被刷光
 *
 * 只做上限保护，不做精确配额计费，所以固定窗口就够，不必上令牌桶。
 */

const buckets = new Map();
let lastSweep = 0;

/** 顺手清理过期桶，避免长期运行后 Map 无限增长 */
function sweep(now) {
  if (now - lastSweep < 60_000) return;
  lastSweep = now;
  for (const [k, v] of buckets) {
    if (now > v.reset) buckets.delete(k);
  }
}

/**
 * @param {object} opts
 * @param {number} opts.windowMs 窗口长度
 * @param {number} opts.max      窗口内允许次数
 * @param {string} opts.scope    命名空间，不同接口互不干扰
 * @param {(req:any)=>string} [opts.keyFn] 自定义 key，默认 req.ip
 */
export function rateLimit({ windowMs = 60_000, max = 60, scope = 'default', keyFn } = {}) {
  return (req, res, next) => {
    const now = Date.now();
    sweep(now);

    const id = keyFn ? keyFn(req) : req.ip;
    const key = `${scope}|${id}`;
    let b = buckets.get(key);
    if (!b || now > b.reset) {
      b = { count: 0, reset: now + windowMs };
      buckets.set(key, b);
    }
    b.count += 1;

    res.setHeader('X-RateLimit-Limit', String(max));
    res.setHeader('X-RateLimit-Remaining', String(Math.max(0, max - b.count)));
    res.setHeader('X-RateLimit-Reset', String(Math.ceil(b.reset / 1000)));

    if (b.count > max) {
      res.setHeader('Retry-After', String(Math.max(1, Math.ceil((b.reset - now) / 1000))));
      return res.status(429).json({
        ok: false,
        reason: 'RATE_LIMIT',
        message: '请求过于频繁，请稍后再试'
      });
    }
    return next();
  };
}

/** 全局预算桶，key 固定，进程内共享 */
const budgets = new Map();

/**
 * 消耗一次上游预算。
 * 放在真正发起第三方请求之前调用，缓存命中的请求不占预算。
 *
 * @returns {boolean} true 放行，false 已超预算
 */
export function takeBudget(name, { windowMs = 60_000, max = 300 } = {}) {
  const now = Date.now();
  let b = budgets.get(name);
  if (!b || now > b.reset) {
    b = { count: 0, reset: now + windowMs };
    budgets.set(name, b);
  }
  if (b.count >= max) return false;
  b.count += 1;
  return true;
}

/** 供 /health 观测当前预算余量 */
export function budgetSnapshot(name, max = 300) {
  const b = budgets.get(name);
  if (!b || Date.now() > b.reset) return { used: 0, max };
  return { used: b.count, max };
}
