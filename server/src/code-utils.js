/**
 * 卡密编解码与生成，routes / admin / 脚本共用。
 * 去掉易混淆字符 I O 0 1，避免用户拨号时输错。
 */
import crypto from 'node:crypto';
import * as store from './store.js';

const ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function normalizeCode(raw) {
  return String(raw || '').replace(/[\s-]/g, '').toUpperCase().slice(0, 32);
}

export function withDashes(plain) {
  return `LOC-${plain.slice(0, 4)}-${plain.slice(4, 8)}-${plain.slice(8, 12)}`;
}

function pick(n) {
  let s = '';
  for (let i = 0; i < n; i += 1) s += ALPHABET[crypto.randomInt(ALPHABET.length)];
  return s;
}

export function newCode() {
  return `LOC-${pick(4)}-${pick(4)}-${pick(4)}`;
}

/** 支持带横线 / 不带横线 / 小写输入，统一解析到库里的记录 */
export function resolveCode(raw) {
  const direct = store.get(String(raw || '').trim().toUpperCase());
  if (direct) return direct;
  const plain = normalizeCode(raw);
  if (plain.startsWith('LOC') && plain.length > 3) {
    return store.get(withDashes(plain.slice(3)));
  }
  return null;
}

/**
 * 生成一批卡密记录。
 * 套餐的 total / days / price 在生成时快照，之后改套餐不影响已生成的卡密。
 */
export function buildRecords(plan, count, { note = '', batchId = null } = {}) {
  const now = Date.now();
  const records = [];
  const seen = new Set();
  let guard = 0;
  while (records.length < count && guard < count * 40) {
    guard += 1;
    const code = newCode();
    if (seen.has(code) || store.get(code)) continue;
    seen.add(code);
    records.push({
      code,
      planId: plan.id,
      planName: plan.name,
      total: plan.total,
      days: plan.days,
      price: plan.price,
      used: 0,
      activatedAt: null,
      expireAt: null,
      deviceId: null,
      status: 'unused',
      lastSession: null,
      lastConsumeAt: null,
      rebindCount: 0,
      createdAt: now,
      soldAt: null,
      batchId,
      note: String(note || '').slice(0, 200)
    });
  }
  return records;
}

const STATUS_LABEL = {
  unused: '未使用',
  active: '使用中',
  exhausted: '已用尽',
  expired: '已过期',
  disabled: '已禁用'
};

export function statusLabel(s) {
  return STATUS_LABEL[s] || s;
}

function fmtTime(ts) {
  if (!ts) return '';
  const d = new Date(ts);
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`;
}

const CSV_HEADER = [
  '卡密',
  '套餐',
  '次数',
  '已用',
  '剩余',
  '状态',
  '绑定设备',
  '激活时间',
  '到期时间',
  '备注',
  '批次',
  '生成时间'
];

function csvCell(v) {
  const s = String(v ?? '');
  return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}

/** 带 BOM，Excel 直接双击不乱码 */
export function toCsv(items) {
  const rows = items.map((r) =>
    [
      r.code,
      r.planName || r.planId,
      r.total,
      r.used,
      Math.max(0, (r.total || 0) - (r.used || 0)),
      statusLabel(store.deriveStatus(r)),
      r.deviceId || '',
      fmtTime(r.activatedAt),
      fmtTime(r.expireAt),
      r.note || '',
      r.batchId || '',
      fmtTime(r.createdAt)
    ]
      .map(csvCell)
      .join(',')
  );
  return `\uFEFF${CSV_HEADER.join(',')}\n${rows.join('\n')}\n`;
}
