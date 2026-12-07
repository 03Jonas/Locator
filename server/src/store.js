/**
 * 卡密存储（JSON 文件，单进程）
 *
 * 数据量在万级以内完全够用；换 MySQL 时只需替换本文件的读写实现，
 * 上层 routes / admin 不需要改。
 *
 * 文件：
 *   data/licenses.json   卡密主数据
 *   data/events.jsonl    业务事件（激活 / 核销），只追加，用于后台趋势
 */
import fs from 'node:fs';
import path from 'node:path';
import * as plans from './plans.js';

const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const FILE = path.join(DATA_DIR, 'licenses.json');
const EVENT_FILE = path.join(DATA_DIR, 'events.jsonl');
const MAX_EVENTS = 20000;

/** @type {{ codes: Record<string, any> }} */
let db = { codes: {} };
/** @type {Array<{t:number,type:string,code:string,planId:string}>} */
let events = [];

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
      if (!db.codes) db.codes = {};
    } catch (e) {
      console.error('[store] licenses.json 解析失败，已备份并重建', e.message);
      fs.copyFileSync(FILE, `${FILE}.broken.${Date.now()}`);
      db = { codes: {} };
    }
  } else {
    persist();
  }

  // 老数据没有套餐快照，按当前套餐补齐，避免改套餐后老卡密失效
  let patched = 0;
  for (const record of Object.values(db.codes)) {
    const plan = plans.get(record.planId);
    let dirty = false;
    if (plan) {
      if (record.planName === undefined) (record.planName = plan.name), (dirty = true);
      if (record.days === undefined) (record.days = plan.days), (dirty = true);
      if (record.price === undefined) (record.price = plan.price), (dirty = true);
    }
    if (record.batchId === undefined) (record.batchId = null), (dirty = true);
    if (record.note === undefined) (record.note = ''), (dirty = true);
    if (dirty) patched += 1;
  }
  if (patched) persist();

  if (fs.existsSync(EVENT_FILE)) {
    try {
      const lines = fs.readFileSync(EVENT_FILE, 'utf8').split('\n').filter(Boolean);
      events = lines
        .slice(-MAX_EVENTS)
        .map((l) => {
          try {
            return JSON.parse(l);
          } catch {
            return null;
          }
        })
        .filter(Boolean);
    } catch {
      events = [];
    }
  }

  console.log(`[store] 已加载 ${Object.keys(db.codes).length} 条卡密，${events.length} 条事件`);
}

export function get(code) {
  return db.codes[code] || null;
}

/** 某账号名下的全部卡密，按激活时间倒序（最近用的排前面） */
export function findByAccount(accountId) {
  if (!accountId) return [];
  return Object.values(db.codes)
    .filter((r) => r.accountId === accountId)
    .sort((a, b) => (b.activatedAt || 0) - (a.activatedAt || 0));
}

export function put(record) {
  db.codes[record.code] = record;
  persist();
  return record;
}

export function update(record) {
  db.codes[record.code] = record;
  persist();
  return record;
}

export function bulkCreate(records) {
  let created = 0;
  for (const r of records) {
    if (!db.codes[r.code]) {
      db.codes[r.code] = r;
      created++;
    }
  }
  persist();
  return created;
}

export function remove(code) {
  if (!db.codes[code]) return false;
  delete db.codes[code];
  persist();
  return true;
}

export function removeMany(codes = []) {
  let n = 0;
  for (const code of codes) {
    if (db.codes[code]) {
      delete db.codes[code];
      n += 1;
    }
  }
  if (n) persist();
  return n;
}

/** 展示用状态：未使用 / 使用中 / 已用尽 / 已过期 / 已禁用 */
export function deriveStatus(record, now = Date.now()) {
  if (record.status === 'disabled') return 'disabled';
  if (!record.activatedAt) return 'unused';
  if (record.expireAt && now > record.expireAt) return 'expired';
  if ((record.total || 0) - (record.used || 0) <= 0) return 'exhausted';
  return 'active';
}

function remainingOf(record) {
  return Math.max(0, (record.total || 0) - (record.used || 0));
}

/** 列表查询：筛选 + 分页 + 排序（默认按生成时间倒序） */
export function query({
  q = '',
  planId = '',
  status = '',
  batchId = '',
  page = 1,
  size = 20,
  cap = 200,
  sort = 'createdAt',
  order = 'desc'
} = {}) {
  const now = Date.now();
  const keyword = String(q || '').trim().toUpperCase();
  let items = Object.values(db.codes).map((r) => ({
    ...r,
    remaining: remainingOf(r),
    displayStatus: deriveStatus(r, now)
  }));

  if (keyword) {
    items = items.filter(
      (r) =>
        String(r.code).toUpperCase().includes(keyword) ||
        String(r.deviceId || '').toUpperCase().includes(keyword) ||
        String(r.note || '').toUpperCase().includes(keyword)
    );
  }
  if (planId) items = items.filter((r) => r.planId === planId);
  if (batchId) items = items.filter((r) => r.batchId === batchId);
  if (status) items = items.filter((r) => r.displayStatus === status);

  const summary = {
    total: items.length,
    unused: items.filter((r) => r.displayStatus === 'unused').length,
    active: items.filter((r) => r.displayStatus === 'active').length,
    exhausted: items.filter((r) => r.displayStatus === 'exhausted').length,
    expired: items.filter((r) => r.displayStatus === 'expired').length,
    disabled: items.filter((r) => r.displayStatus === 'disabled').length
  };

  const dir = order === 'asc' ? 1 : -1;
  items.sort((a, b) => {
    if (sort === 'expireAt') return (((a.expireAt || 0) - (b.expireAt || 0)) * dir);
    if (sort === 'used') return (((a.used || 0) - (b.used || 0)) * dir);
    return (((a.createdAt || 0) - (b.createdAt || 0)) * dir);
  });

  const sizeSafe = Math.min(Math.max(Number(size) || 20, 1), cap);
  const pageSafe = Math.max(Number(page) || 1, 1);
  const start = (pageSafe - 1) * sizeSafe;

  return {
    total: items.length,
    page: pageSafe,
    size: sizeSafe,
    pages: Math.max(1, Math.ceil(items.length / sizeSafe)),
    summary,
    items: items.slice(start, start + sizeSafe)
  };
}

/** 导出用：返回全部命中项，不分页 */
export function queryAll(opts = {}) {
  const res = query({ ...opts, page: 1, size: Number.MAX_SAFE_INTEGER, cap: Number.MAX_SAFE_INTEGER });
  return res.items;
}

export function stats() {
  const all = Object.values(db.codes);
  const now = Date.now();
  const statuses = all.map((r) => deriveStatus(r, now));
  return {
    total: all.length,
    unused: statuses.filter((s) => s === 'unused').length,
    active: statuses.filter((s) => s === 'active').length,
    exhausted: statuses.filter((s) => s === 'exhausted').length,
    expired: statuses.filter((s) => s === 'expired').length,
    disabled: statuses.filter((s) => s === 'disabled').length,
    activated: all.filter((r) => r.activatedAt).length,
    usedTimes: all.reduce((n, r) => n + (r.used || 0), 0),
    remainingTimes: all.reduce((n, r) => n + remainingOf(r), 0),
    revenue: all
      .filter((r) => r.activatedAt)
      .reduce((n, r) => n + (r.price || 0), 0)
  };
}

/** 各套餐的卡密分布 */
export function planBreakdown() {
  const now = Date.now();
  const map = new Map();
  for (const r of Object.values(db.codes)) {
    const key = r.planId || 'unknown';
    const entry = map.get(key) || {
      planId: key,
      planName: r.planName || key,
      codes: 0,
      unused: 0,
      activated: 0,
      usedTimes: 0
    };
    entry.codes += 1;
    entry.usedTimes += r.used || 0;
    const st = deriveStatus(r, now);
    if (st === 'unused') entry.unused += 1;
    if (r.activatedAt) entry.activated += 1;
    map.set(key, entry);
  }
  return [...map.values()].sort((a, b) => b.codes - a.codes);
}

/** 按批次聚合 */
export function batches() {
  const map = new Map();
  for (const r of Object.values(db.codes)) {
    const key = r.batchId || 'legacy';
    const entry = map.get(key) || {
      batchId: key,
      planId: r.planId,
      planName: r.planName || r.planId,
      createdAt: r.createdAt || 0,
      codes: 0,
      activated: 0,
      usedTimes: 0,
      note: r.note || ''
    };
    entry.codes += 1;
    entry.usedTimes += r.used || 0;
    if (r.activatedAt) entry.activated += 1;
    entry.createdAt = Math.min(entry.createdAt || r.createdAt || 0, r.createdAt || 0);
    map.set(key, entry);
  }
  return [...map.values()].sort((a, b) => b.createdAt - a.createdAt);
}

/** 即将到期（默认 7 天内） */
export function expiringSoon(withinDays = 7, limit = 8) {
  const now = Date.now();
  const end = now + withinDays * 24 * 60 * 60 * 1000;
  return Object.values(db.codes)
    .filter((r) => r.expireAt && r.expireAt > now && r.expireAt <= end && remainingOf(r) > 0)
    .sort((a, b) => a.expireAt - b.expireAt)
    .slice(0, limit)
    .map((r) => ({
      code: r.code,
      planName: r.planName || r.planId,
      expireAt: r.expireAt,
      remaining: remainingOf(r)
    }));
}

// ---------------------------------------------------------------- 事件

export function recordEvent(type, record, extra = {}) {
  const ev = {
    t: Date.now(),
    type,
    code: record.code,
    planId: record.planId,
    ...extra
  };
  events.push(ev);
  if (events.length > MAX_EVENTS) events = events.slice(-MAX_EVENTS);
  try {
    ensureDir();
    fs.appendFileSync(EVENT_FILE, `${JSON.stringify(ev)}\n`, 'utf8');
  } catch (e) {
    console.error('[store] 事件写入失败', e.message);
  }
  return ev;
}

/** 近 n 天按日聚合，返回从早到晚的连续日期 */
export function dailyTrend(days = 7) {
  const dayMs = 24 * 60 * 60 * 1000;
  const start = new Date();
  start.setHours(0, 0, 0, 0);
  const startMs = start.getTime() - (days - 1) * dayMs;

  const buckets = new Map();
  for (let i = 0; i < days; i += 1) {
    const d = new Date(startMs + i * dayMs);
    const key = `${d.getMonth() + 1}-${d.getDate()}`;
    buckets.set(key, { date: key, activate: 0, consume: 0 });
  }

  for (const ev of events) {
    if (ev.t < startMs) continue;
    const d = new Date(ev.t);
    const key = `${d.getMonth() + 1}-${d.getDate()}`;
    const b = buckets.get(key);
    if (!b) continue;
    if (ev.type === 'activate') b.activate += 1;
    if (ev.type === 'consume') b.consume += 1;
  }
  return [...buckets.values()];
}

export function todayCounts() {
  const start = new Date();
  start.setHours(0, 0, 0, 0);
  let activate = 0;
  let consume = 0;
  for (const ev of events) {
    if (ev.t < start.getTime()) continue;
    if (ev.type === 'activate') activate += 1;
    if (ev.type === 'consume') consume += 1;
  }
  return { activate, consume };
}
