/**
 * 可选账号体系
 *
 * 设计前提：卡密本身才是商品，账号只是「把额度从设备上解绑，挂到人身上」。
 * 所以不登录也能完整使用；绑定邮箱是自愿的增值动作。
 *
 * 绑定后带来的唯一变化：换设备不必消耗自助换绑次数，用邮箱验证码在新设备
 * 登录即可把同一张卡密的剩余次数带过去。没绑邮箱的卡密仍按设备绑定走。
 *
 * 存储：data/accounts.json（独立于 licenses.json，各自职责清晰）
 * 验证码：进程内存，5 分钟有效；重启丢失可接受，用户重新获取即可。
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { sign, verify } from './token.js';
import { sendVerifyCode } from './mailer.js';
import { badRequest, HttpError } from './http-error.js';

const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const FILE = path.join(DATA_DIR, 'accounts.json');

const CODE_TTL_MS = Number(process.env.CODE_TTL_SECONDS || 300) * 1000;
const RESEND_MS = Number(process.env.CODE_RESEND_SECONDS || 60) * 1000;
const MAX_ATTEMPTS = 5;
const MAX_PER_DAY = 20;
/** 账号 token 有效期：一个月。过期只是要重新收一次验证码，不影响已有额度 */
const ACCOUNT_TOKEN_TTL_MS = 30 * 24 * 60 * 60 * 1000;

/** @type {{ accounts: Record<string, any> }} */
let db = { accounts: {} };
/** email(小写) → account，避免每次按邮箱线性扫 */
const byEmail = new Map();
/** email → { code, exp, attempts, sentAt } */
const pending = new Map();
/** email → { dayKey, count }，防同一邮箱一天内被反复索取 */
const dayCounters = new Map();

function ensureDir() {
  if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });
}

function persist() {
  ensureDir();
  const tmp = `${FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(db, null, 2), 'utf8');
  fs.renameSync(tmp, FILE);
}

export function init() {
  ensureDir();
  if (fs.existsSync(FILE)) {
    try {
      db = JSON.parse(fs.readFileSync(FILE, 'utf8'));
      if (!db.accounts) db.accounts = {};
    } catch (e) {
      console.error('[accounts] accounts.json 解析失败，已备份并重建', e.message);
      fs.copyFileSync(FILE, `${FILE}.broken.${Date.now()}`);
      db = { accounts: {} };
    }
  } else {
    persist();
  }

  for (const acc of Object.values(db.accounts)) {
    if (acc && acc.email) byEmail.set(acc.email, acc);
  }
  console.log(`[accounts] 已加载 ${Object.keys(db.accounts).length} 个账号`);
}

/** 邮箱规范化：统一小写、去空格。格式只做基本校验，不追求 RFC 完全合规 */
export function normalizeEmail(raw) {
  const email = String(raw || '').trim().toLowerCase();
  if (!email) throw badRequest('请输入邮箱');
  if (email.length > 120) throw badRequest('邮箱过长');
  if (!/^[^\s@]+@[^\s@]+\.[a-z]{2,}$/i.test(email)) throw badRequest('邮箱格式不正确');
  return email;
}

function accountIdOf(email) {
  return crypto.createHash('sha256').update(`locator|${email}`).digest('hex').slice(0, 20);
}

function dayKeyOf(now) {
  const d = new Date(now);
  return `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`;
}

export function getById(id) {
  return db.accounts[id] || null;
}

export function getByEmail(email) {
  return byEmail.get(String(email || '').toLowerCase()) || null;
}

/**
 * 发送验证码。
 * 冷却期内、当日超限、发送失败都会给出可读中文提示。
 */
export async function sendCode(rawEmail) {
  const email = normalizeEmail(rawEmail);
  const now = Date.now();

  const prev = pending.get(email);
  if (prev && now - prev.sentAt < RESEND_MS) {
    const wait = Math.ceil((RESEND_MS - (now - prev.sentAt)) / 1000);
    throw new HttpError(429, `请 ${wait} 秒后再获取验证码`);
  }

  const dayKey = dayKeyOf(now);
  const counter = dayCounters.get(email);
  const usedToday = counter && counter.dayKey === dayKey ? counter.count : 0;
  if (usedToday >= MAX_PER_DAY) {
    throw new HttpError(429, '今天获取验证码的次数已达上限，请明天再试');
  }

  const code = String(crypto.randomInt(0, 1_000_000)).padStart(6, '0');
  const record = { code, exp: now + CODE_TTL_MS, attempts: 0, sentAt: now };
  pending.set(email, record);
  dayCounters.set(email, { dayKey, count: usedToday + 1 });

  try {
    const r = await sendVerifyCode(email, code);
    return {
      expiresIn: Math.round(CODE_TTL_MS / 1000),
      dev: r.dev,
      // 只有开发模式才把码回给客户端，方便真机联调；生产永远不会带这个字段
      devCode: r.dev ? code : undefined
    };
  } catch (e) {
    // 发不出去就把冷却一起撤掉，否则用户要干等 60 秒才能重试
    pending.delete(email);
    if (counter && counter.dayKey === dayKey) counter.count = Math.max(0, usedToday);
    throw e;
  }
}

/**
 * 校验验证码，通过则返回（必要时新建）账号。
 * 账号随绑定动作自然产生，没有单独的「注册」步骤。
 */
export function verifyCode(rawEmail, input) {
  const email = normalizeEmail(rawEmail);
  const now = Date.now();

  const rec = pending.get(email);
  if (!rec) throw badRequest('请先获取验证码');
  if (now > rec.exp) {
    pending.delete(email);
    throw badRequest('验证码已过期，请重新获取');
  }

  rec.attempts += 1;
  if (rec.attempts > MAX_ATTEMPTS) {
    pending.delete(email);
    throw new HttpError(429, '验证码错误次数过多，请重新获取');
  }

  if (String(input || '').trim() !== rec.code) {
    throw badRequest(`验证码不正确，还可尝试 ${Math.max(0, MAX_ATTEMPTS - rec.attempts)} 次`);
  }

  pending.delete(email);

  let acc = byEmail.get(email);
  if (!acc) {
    acc = {
      id: accountIdOf(email),
      email,
      createdAt: now,
      lastLoginAt: now
    };
    db.accounts[acc.id] = acc;
    byEmail.set(email, acc);
  } else {
    acc.lastLoginAt = now;
  }
  persist();
  return acc;
}

/** 账号 token，payload 带 t:'acct' 与卡密 token、后台 token 明确区分 */
export function issueToken(account) {
  return sign({ t: 'acct', a: account.id, e: Date.now() + ACCOUNT_TOKEN_TTL_MS });
}

/** 解析账号 token，失败返回 null */
export function readToken(token) {
  const p = verify(token);
  if (!p || p.t !== 'acct' || typeof p.a !== 'string' || !p.a) return null;
  return p;
}
