/**
 * 天地图地名搜索 / 逆地理编码代理
 *
 * 为什么不直连：
 * 1. Key 只在服务端存在，不进 APK；
 * 2. 搜索接口有 QPS 限制，服务端能做缓存和统一限流；
 * 3. 天地图「浏览器端」类型的 Key 要求带 Referer，这里统一补，客户端不用关心。
 *
 * 以后在控制台申请到「服务端」类型的 Key，只要改 .env 的 TIANDITU_KEY 即可，
 * 服务端 Key 不校验 Referer，多带一个头也不会出错。
 */
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { takeBudget } from './rate-limit.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const BASE = 'https://api.tianditu.gov.cn';
const CACHE_TTL_MS = 5 * 60 * 1000;
const CACHE_MAX = 500;

/** 从环境变量读 Key，本地开发回退到 Android 工程的 local.properties，避免两处维护 */
function resolveKey() {
  const fromEnv = (process.env.TIANDITU_KEY || '').trim();
  if (fromEnv) return fromEnv;
  try {
    const p = path.join(__dirname, '..', '..', 'local.properties');
    if (!fs.existsSync(p)) return '';
    const line = fs
      .readFileSync(p, 'utf8')
      .split(/\r?\n/)
      .find((l) => l.trim().startsWith('tianditu.key='));
    return line ? line.split('=')[1].trim() : '';
  } catch {
    return '';
  }
}

let keyCache;
export function tiandituKey() {
  if (keyCache === undefined) keyCache = resolveKey();
  return keyCache;
}

export function hasKey() {
  return tiandituKey().length > 0;
}

const cache = new Map();

function cacheGet(k) {
  const hit = cache.get(k);
  if (!hit) return null;
  if (Date.now() > hit.exp) {
    cache.delete(k);
    return null;
  }
  return hit.data;
}

function cacheSet(k, data) {
  if (cache.size >= CACHE_MAX) {
    const oldest = cache.keys().next().value;
    if (oldest !== undefined) cache.delete(oldest);
  }
  cache.set(k, { exp: Date.now() + CACHE_TTL_MS, data });
}

async function callTdt(pathname, query) {
  // 全局预算：不区分来源，只保护天地图的免费额度被刷光
  const budget = Number(process.env.GEO_UPSTREAM_PER_MIN || 300);
  if (!takeBudget('tianditu', { max: budget })) {
    const err = new Error('地图服务调用量已达本分钟上限');
    err.code = 'BUDGET_EXCEEDED';
    throw err;
  }

  const url = new URL(BASE + pathname);
  for (const [k, v] of Object.entries(query)) url.searchParams.set(k, String(v));
  url.searchParams.set('tk', tiandituKey());

  const resp = await fetch(url, {
    headers: {
      // 浏览器端 Key 必须有 Referer；服务端 Key 带上也无害
      Referer: 'https://www.tianditu.gov.cn/',
      'User-Agent':
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36'
    },
    signal: AbortSignal.timeout(8000)
  });

  if (!resp.ok) throw new Error(`天地图返回 HTTP ${resp.status}`);
  const json = await resp.json();

  // 天地图用 code 表示 Key 权限类错误
  if (json && json.code && json.code !== 0 && !json.pois && !json.result) {
    throw new Error(json.msg || `天地图错误 ${json.code}`);
  }
  return json;
}

const NATIONWIDE_BOUND = '73.0,3.0,136.0,54.0';

/** 真正打天地图的那一层，把 mapBound 显式传进来 */
async function doSearch({ kw, level, start, count, mapBound }) {
  const postStr = {
    keyWord: kw,
    level: Number(level) || 12,
    queryType: 1,
    start: Number(start) || 0,
    count: Math.min(Number(count) || 10, 20),
    // mapBound 是天地图的必填项，缺了会直接 400
    mapBound
  };

  const json = await callTdt('/v2/search', { postStr: JSON.stringify(postStr), type: 'query' });

  const pois = (json.pois || [])
    .map((p) => {
      const [lon, lat] = String(p.lonlat || '').split(',');
      return {
        name: p.name || '',
        address: p.address || '',
        lon: Number(lon),
        lat: Number(lat)
      };
    })
    // 个别 POI 坐标缺失或为 0，直接丢掉，否则地图会飞到几内亚湾
    .filter((p) => Number.isFinite(p.lon) && Number.isFinite(p.lat) && p.lon !== 0 && p.lat !== 0);

  return { count: Number(json.count) || pois.length, pois };
}

/**
 * 地名搜索，返回精简后的 POI 列表。
 *
 * 注意天地图 mapBound 的坑：它不只是「排序偏好」，而是**硬过滤**——
 * 视野外的 POI 直接不返回，连 count 都可能返回总数但 pois 是空的。
 * 所以带视野搜出空结果时必须回退成全国范围，否则用户把地图挪到外地后
 * 就再也搜不到本地地名了，表现为「明明全国都有这个地方却搜不到」。
 */
export async function search({ kw, level = 12, bound, start = 0, count = 10 }) {
  const cacheKey = `s|${kw}|${level}|${bound || ''}|${start}|${count}`;
  const hit = cacheGet(cacheKey);
  if (hit) return hit;

  const local = bound && bound !== NATIONWIDE_BOUND;
  let data = await doSearch({
    kw, level, start, count,
    mapBound: local ? bound : NATIONWIDE_BOUND
  });
  // 视野内没命中就退到全国，scope 告诉客户端这次是按哪个范围出的结果
  let scope = 'national';
  if (local) {
    if (data.pois.length > 0) {
      scope = 'local';
    } else {
      data = await doSearch({ kw, level, start, count, mapBound: NATIONWIDE_BOUND });
    }
  }

  const out = { count: data.count, pois: data.pois, scope };
  cacheSet(cacheKey, out);
  return out;
}

/** 逆地理编码，把坐标换成人能看懂的地名 */export async function reverse({ lon, lat }) {
  const cacheKey = `r|${Number(lon).toFixed(5)}|${Number(lat).toFixed(5)}`;
  const hit = cacheGet(cacheKey);
  if (hit) return hit;

  const postStr = { lon: Number(lon), lat: Number(lat), ver: 1 };
  const json = await callTdt('/geocoder', { postStr: JSON.stringify(postStr), type: 'geocode' });

  const result = json.result || {};
  const comp = result.addressComponent || {};
  const data = {
    address: result.formatted_address || '',
    // 拼一个短标签，比完整地址更适合放在卡片上
    short:
      [comp.city, comp.county, comp.poi || comp.town].filter(Boolean).join('') ||
      result.formatted_address ||
      ''
  };
  cacheSet(cacheKey, data);
  return data;
}

/**
 * 正向地理编码：地名 → 坐标。
 *
 * 用途：设备定位拿不到点时，客户端用 IP 反查出「省 市」，再由这里换成坐标。
 * 城市名到坐标的精度是城市中心，误差几十公里，只适合当「回到我所在城市」的兜底。
 */
export async function geocode({ kw }) {
  const cacheKey = `g|${kw}`;
  const hit = cacheGet(cacheKey);
  if (hit) return hit;

  const json = await callTdt('/geocoder', { ds: JSON.stringify({ keyWord: kw }) });
  const loc = json.location || {};
  const lon = Number(loc.lon);
  const lat = Number(loc.lat);
  if (!Number.isFinite(lon) || !Number.isFinite(lat) || lon === 0 || lat === 0) {
    throw new Error('没有匹配到该地名');
  }
  const data = {
    lon,
    lat,
    level: loc.level || '',
    address: loc.address || loc.keyWord || kw
  };
  cacheSet(cacheKey, data);
  return data;
}
