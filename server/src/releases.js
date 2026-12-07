/**
 * 安装包版本管理（JSON 索引 + 本地文件）
 *
 * 数据：
 *   data/releases.json   版本索引
 *   data/apk/<file>      APK 实体
 *
 * 只做「存 + 列 + 取」，不含业务判断。上传大小上限由调用方（admin 路由）控制。
 */
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';

const DATA_DIR = process.env.DATA_DIR || path.join(process.cwd(), 'data');
const INDEX_FILE = path.join(DATA_DIR, 'releases.json');
const APK_DIR = path.join(DATA_DIR, 'apk');

/** @type {Array<{id:string,versionName:string,versionCode:number,notes:string,file:string,size:number,sha256:string,createdAt:number}>} */
let items = [];

function ensureDir() {
  if (!fs.existsSync(APK_DIR)) fs.mkdirSync(APK_DIR, { recursive: true });
}

function persist() {
  ensureDir();
  const tmp = `${INDEX_FILE}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify({ releases: items }, null, 2), 'utf8');
  fs.renameSync(tmp, INDEX_FILE);
}

export function init() {
  ensureDir();
  if (fs.existsSync(INDEX_FILE)) {
    try {
      const raw = JSON.parse(fs.readFileSync(INDEX_FILE, 'utf8'));
      items = Array.isArray(raw.releases) ? raw.releases : [];
    } catch (e) {
      console.error('[releases] 索引损坏，按空处理', e.message);
      items = [];
    }
  }
  // 清掉索引里已经没有记录的孤儿文件，避免磁盘越积越多
  try {
    const known = new Set(items.map((i) => i.file));
    for (const f of fs.readdirSync(APK_DIR)) {
      if (!known.has(f)) fs.unlinkSync(path.join(APK_DIR, f));
    }
  } catch (e) {
    console.error('[releases] 清理孤儿文件失败', e.message);
  }
}

/** 版本号倒序，最新的在最前 */
export function list() {
  return [...items].sort((a, b) => b.versionCode - a.versionCode || b.createdAt - a.createdAt);
}

export function latest() {
  return list()[0] || null;
}

export function find(id) {
  return items.find((i) => i.id === id) || null;
}

export function filePath(item) {
  return path.join(APK_DIR, item.file);
}

/**
 * 写入一个新版本。
 *
 * @param {{versionName:string, versionCode:number, notes?:string, buffer:Buffer, ext?:string}} input
 */
export function add({ versionName, versionCode, notes = '', buffer, ext = 'apk' }) {
  ensureDir();
  const id = crypto.randomBytes(6).toString('hex');
  const safeName = String(versionName).replace(/[^\w.\-]/g, '_').slice(0, 32) || 'build';
  const file = `${safeName}-${id}.${ext}`;
  fs.writeFileSync(path.join(APK_DIR, file), buffer);
  const item = {
    id,
    versionName: String(versionName).slice(0, 40),
    versionCode: Number(versionCode) || 0,
    notes: String(notes).slice(0, 2000),
    file,
    size: buffer.length,
    sha256: crypto.createHash('sha256').update(buffer).digest('hex'),
    createdAt: Date.now()
  };
  items.push(item);
  persist();
  return item;
}

export function remove(id) {
  const idx = items.findIndex((i) => i.id === id);
  if (idx < 0) return null;
  const [item] = items.splice(idx, 1);
  try {
    fs.unlinkSync(path.join(APK_DIR, item.file));
  } catch {
    // 文件已不在也无所谓，索引删掉即可
  }
  persist();
  return item;
}

export function totalSize() {
  return items.reduce((s, i) => s + (i.size || 0), 0);
}
