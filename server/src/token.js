import './env.js';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

/**
 * token 签名密钥。
 *
 * 之前直接 `process.env.SESSION_SECRET || '默认串'`，一旦部署时漏配，攻击者就能
 * 用公开的默认串伪造后台 token（payload 就是 {a:1}）和任意卡密 token。
 *
 * 现在的取值顺序：
 *   1. .env 里配了且长度 ≥ 32 → 用配置值
 *   2. 否则读 DATA_DIR/.session-secret（0600，首次自动生成 32 字节随机值）
 *   3. 文件也写不了 → 生产环境直接拒绝启动；开发环境用进程内随机值
 *
 * 这样「忘了配」不会退化成「用公开密钥」，也不用为了修漏洞强制停机。
 */
const DEFAULT_SECRET = 'dev-only-change-me-before-deploy';
const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const SECRET_FILE = path.join(DATA_DIR, '.session-secret');

function resolveSecret() {
  const fromEnv = String(process.env.SESSION_SECRET || '').trim();
  if (fromEnv && fromEnv !== DEFAULT_SECRET && fromEnv.length >= 32) return fromEnv;
  if (fromEnv && fromEnv !== DEFAULT_SECRET) {
    console.warn('[token] SESSION_SECRET 长度不足 32，已忽略（用默认串等于没有签名保护）');
  }

  try {
    if (fs.existsSync(SECRET_FILE)) {
      const saved = fs.readFileSync(SECRET_FILE, 'utf8').trim();
      if (saved.length >= 32) return saved;
    }
    const generated = crypto.randomBytes(32).toString('hex');
    fs.mkdirSync(DATA_DIR, { recursive: true });
    fs.writeFileSync(SECRET_FILE, generated, { encoding: 'utf8', mode: 0o600 });
    console.warn(`[token] 未配置 SESSION_SECRET，已生成持久化密钥 → ${SECRET_FILE}`);
    return generated;
  } catch (e) {
    if (process.env.NODE_ENV === 'production') {
      throw new Error(
        `未配置 SESSION_SECRET 且无法写入 ${SECRET_FILE}（${e.message}），拒绝以默认密钥启动`
      );
    }
    console.warn('[token] 持久化密钥失败，改用进程内随机密钥（重启后所有 token 失效）', e.message);
    return crypto.randomBytes(32).toString('hex');
  }
}

const SECRET = resolveSecret();

function hmac(body) {
  return crypto.createHmac('sha256', SECRET).update(body).digest('base64url');
}

/**
 * payload: { c: 卡密, d: deviceId, e: 过期毫秒时间戳 }
 */
export function sign(payload) {
  const body = Buffer.from(JSON.stringify(payload)).toString('base64url');
  return `${body}.${hmac(body)}`;
}

export function verify(token) {
  if (typeof token !== 'string' || !token.includes('.')) return null;
  const idx = token.lastIndexOf('.');
  const body = token.slice(0, idx);
  const sig = token.slice(idx + 1);
  if (!body || !sig) return null;

  const expect = hmac(body);
  const a = Buffer.from(sig);
  const b = Buffer.from(expect);
  if (a.length !== b.length) return null;
  if (!crypto.timingSafeEqual(a, b)) return null;

  try {
    const payload = JSON.parse(Buffer.from(body, 'base64url').toString('utf8'));
    if (typeof payload.e === 'number' && Date.now() > payload.e) return null;
    return payload;
  } catch {
    return null;
  }
}
