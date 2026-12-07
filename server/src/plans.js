/**
 * 套餐配置（可后台管理）
 *
 * 存储：data/plans.json，首次启动用下面的 SEED 初始化。
 * 后台改动实时生效，客户端 GET /v1/plans 拉取，无需发版。
 *
 * 注意：卡密在生成时会把套餐的 total / days / price 快照进自身记录。
 * 因此改套餐只影响「以后生成的卡密」，已售出的卡密不受影响——这是刻意的。
 */
import fs from 'node:fs';
import path from 'node:path';
import { badRequest, conflict, notFound } from './http-error.js';

const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const FILE = path.join(DATA_DIR, 'plans.json');

const SEED = [
  {
    id: 'trial',
    name: '体验包',
    price: 5,
    total: 8,
    days: 7,
    tagline: '先试试能不能用',
    highlight: false,
    active: true
  },
  {
    id: 'month',
    name: '主力包',
    price: 12,
    total: 30,
    days: 30,
    tagline: '每天一次也够用',
    highlight: true,
    active: true
  },
  {
    id: 'year',
    name: '长期包',
    price: 25,
    total: 100,
    days: 365,
    tagline: '一年不用再想',
    highlight: false,
    active: true
  }
];

/** @type {any[]} 已按 sort 升序 */
let plans = [];

function persist() {
  if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });
  const tmp = `${FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify({ plans }, null, 2), 'utf8');
  fs.renameSync(tmp, FILE);
}

function sortAll() {
  plans.sort((a, b) => (a.sort ?? 0) - (b.sort ?? 0) || String(a.id).localeCompare(String(b.id)));
}

export function init() {
  if (fs.existsSync(FILE)) {
    try {
      const raw = JSON.parse(fs.readFileSync(FILE, 'utf8'));
      plans = Array.isArray(raw.plans) ? raw.plans : [];
    } catch (e) {
      console.error('[plans] plans.json 解析失败，已备份并重建', e.message);
      fs.copyFileSync(FILE, `${FILE}.broken.${Date.now()}`);
      plans = [];
    }
  }
  if (!plans.length) {
    const now = Date.now();
    plans = SEED.map((p, i) => ({ ...p, sort: i + 1, createdAt: now, updatedAt: now }));
    persist();
  }
  sortAll();
  console.log(`[plans] 已加载 ${plans.length} 个套餐`);
}

export function all() {
  sortAll();
  return plans.map((p) => ({ ...p }));
}

export function listActive() {
  return all().filter((p) => p.active !== false);
}

export function get(id) {
  const p = plans.find((x) => x.id === id);
  return p ? { ...p } : null;
}

function toInt(value, field, min, max) {
  const n = Number(value);
  if (!Number.isFinite(n) || !Number.isInteger(n)) throw badRequest(`${field}必须是整数`);
  if (n < min || n > max) throw badRequest(`${field}需在 ${min}–${max} 之间`);
  return n;
}

function toPrice(value) {
  const n = Number(value);
  if (!Number.isFinite(n) || n < 0 || n > 99999) throw badRequest('价格需在 0–99999 之间');
  return Math.round(n * 100) / 100;
}

function toText(value, field, max) {
  const s = String(value ?? '').trim();
  if (s.length > max) throw badRequest(`${field}不能超过 ${max} 个字符`);
  return s;
}

function genId() {
  return `p${Date.now().toString(36).slice(-5)}${Math.floor(Math.random() * 1296).toString(36)}`;
}

export function create(input = {}) {
  const name = toText(input.name, '套餐名称', 24);
  if (!name) throw badRequest('请填写套餐名称');

  let id = String(input.id || '').trim().toLowerCase();
  if (!id) id = genId();
  if (!/^[a-z0-9][a-z0-9-]{0,19}$/.test(id)) {
    throw badRequest('标识只能用数字、小写字母和短横线，且不能以短横线开头');
  }
  if (get(id)) throw conflict('该标识已存在，换一个');

  const maxSort = plans.reduce((m, p) => Math.max(m, p.sort ?? 0), 0);
  const now = Date.now();
  const plan = {
    id,
    name,
    price: toPrice(input.price),
    total: toInt(input.total, '次数', 1, 100000),
    days: toInt(input.days, '有效期', 1, 3650),
    tagline: toText(input.tagline, '副标题', 40),
    highlight: Boolean(input.highlight),
    active: input.active === undefined ? true : Boolean(input.active),
    sort: Number.isInteger(input.sort) ? input.sort : maxSort + 1,
    createdAt: now,
    updatedAt: now
  };
  plans.push(plan);
  persist();
  return { ...plan };
}

export function update(id, patch = {}) {
  const plan = plans.find((x) => x.id === id);
  if (!plan) throw notFound('套餐不存在');

  if (patch.name !== undefined) {
    const name = toText(patch.name, '套餐名称', 24);
    if (!name) throw badRequest('套餐名称不能为空');
    plan.name = name;
  }
  if (patch.price !== undefined) plan.price = toPrice(patch.price);
  if (patch.total !== undefined) plan.total = toInt(patch.total, '次数', 1, 100000);
  if (patch.days !== undefined) plan.days = toInt(patch.days, '有效期', 1, 3650);
  if (patch.tagline !== undefined) plan.tagline = toText(patch.tagline, '副标题', 40);
  if (patch.highlight !== undefined) plan.highlight = Boolean(patch.highlight);
  if (patch.active !== undefined) plan.active = Boolean(patch.active);
  if (patch.sort !== undefined) plan.sort = Number(patch.sort);

  plan.updatedAt = Date.now();
  persist();
  return { ...plan };
}

export function remove(id) {
  const idx = plans.findIndex((x) => x.id === id);
  if (idx < 0) throw notFound('套餐不存在');
  const [removed] = plans.splice(idx, 1);
  persist();
  return { ...removed };
}

/** 用 id 数组重排顺序 */
export function reorder(ids = []) {
  const set = new Set(ids);
  if (set.size !== ids.length) throw badRequest('排序列表存在重复项');
  const known = new Set(plans.map((p) => p.id));
  for (const id of ids) if (!known.has(id)) throw badRequest(`未知套餐标识：${id}`);

  ids.forEach((id, i) => {
    const p = plans.find((x) => x.id === id);
    if (p) p.sort = i + 1;
  });
  // 未出现在列表里的（理论上不会有）排到最后
  let next = ids.length + 1;
  for (const p of plans) if (!set.has(p.id)) p.sort = next++;
  sortAll();
  persist();
  return all();
}
