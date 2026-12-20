# Locator 授权服务

卡密激活 + 次数核销 + 设备绑定 + 网页发卡后台。除 express 外零依赖，数据存 JSON 文件，万级卡密量足够。

## 快速开始

```bash
cd server
npm install
cp .env.example .env      # 可选；至少改 ADMIN_PASSWORD
npm start                 # http://127.0.0.1:8787
```

- 网页后台：`http://127.0.0.1:8787/admin/`
- 管理密码：由 `.env` 的 `ADMIN_PASSWORD` 指定；未设置时启动日志会随机生成并打印一次（每次重启变化），登录后顶部会有醒目提示
- 客户端接口自测：`curl http://127.0.0.1:8787/v1/plans`

命令行发卡仍可用（与后台共用同一份套餐）：

```bash
npm run gen -- month 20
```

## 目录

```
server/
├─ src/
│  ├─ index.js       Express 入口、静态资源、限流
│  ├─ env.js         .env 加载（必须最先 import）
│  ├─ config.js      核销规则常量（token 有效期 / 会话复用 / 换绑次数）
│  ├─ plans.js       ★ 套餐存储与校验（data/plans.json）
│  ├─ store.js       卡密存储、查询、事件、统计
│  ├─ code-utils.js  卡密生成、解析、CSV 导出
│  ├─ geo.js         天地图地名搜索 / 逆地理代理（含 5 分钟缓存）
│  ├─ routes.js      客户端接口 activate / consume / quota / plans / geo
│  ├─ admin.js       ★ 后台接口 /v1/admin/*
│  ├─ token.js       HMAC 签发与校验
│  └─ http-error.js  统一业务异常
├─ public/admin/     后台前端（原生 JS，无构建）
├─ scripts/gen-codes.js
└─ data/             licenses.json / accounts.json / plans.json / events.jsonl / audit.jsonl
```

## 数据文件

| 文件 | 内容 | 丢了会怎样 |
|---|---|---|
| `licenses.json` | 卡密主数据（含套餐快照、账号绑定） | 所有用户权益归零，**必须备份** |
| `accounts.json` | 可选邮箱账号（email → 账号 id） | 卡密的账号绑定悬空，换机找不回，需人工处理 |
| `plans.json` | 套餐配置 | 用默认套餐重建，已售卡密不受影响 |
| `events.jsonl` | 激活/核销/绑定事件，用于趋势 | 只丢看板统计，不影响业务 |
| `audit.jsonl` | 后台操作审计 | 只丢审计记录 |

写入用「临时文件 + rename」原子落盘；`events.jsonl` 追加写。

## 客户端接口

### GET /v1/plans
只返回启用中的套餐，按后台排序。App 激活页直接渲染，不硬编码价格。

### POST /v1/activate
```json
{ "code": "LOC-XXXX-XXXX-XXXX", "deviceId": "abc123", "accountToken": "可选" }
```

```json
{
  "ok": true,
  "token": "eyJj...",
  "plan": { "id": "month", "name": "主力包", "price": 12, "total": 30, "days": 30 },
  "total": 30,
  "remaining": 30,
  "expireAt": 1798617581127,
  "rebindCount": 0,
  "accountEmail": null
}
```

带上匹配的 `accountToken` 时，换设备**不计换绑次数**；卡密已绑邮箱而请求没带账号，返回 `ACCOUNT_REQUIRED`，避免卡密号泄露后被陌生人领走。

| reason | HTTP | 含义 |
|---|---|---|
| CODE_NOT_FOUND | 404 | 卡密不存在 |
| CODE_DISABLED | 403 | 已封禁 |
| ACCOUNT_REQUIRED | 409 | 卡密已绑邮箱，需先用该邮箱登录 |
| DEVICE_BOUND | 409 | 已绑其他设备且换绑次数用完 |
| EXPIRED | 410 | 已过期 |
| NO_QUOTA | 402 | 次数用完 |

### POST /v1/consume（旧接口）
```json
{ "token": "...", "deviceId": "abc123", "sessionId": "一次开始-停止的UUID" }
```

返回 `charged: true/false`。同一 `sessionId` 30 分钟内重开返回 `charged: false`，不扣次。

> 0.4.0 起客户端改成本地扣次 + `/sync` 补报，不再调用这里。保留只为让没升级的旧 App 继续能用，新逻辑不要往这儿加。

### POST /v1/sync（离线补报）
```json
{
  "token": "...",
  "deviceId": "abc123",
  "usages": [{ "id": "uuid-1", "at": 1798617581127 }]
}
```

```json
{ "ok": true, "accepted": 1, "acceptedIds": ["uuid-1"], "used": 7, "remaining": 23, "expireAt": 1798617581127 }
```

- 按 `id` 去重，同一个 id 推 N 次只算一次（客户端离线攒着，联网后重传是常态）
- 不做时间/顺序校验：用户确实在离线时用了，如实记账即可。过期或超额也不拒绝，否则客户端会一直重试把队列堵死
- 每个卡密保留最近 500 个已处理 id 用于去重（`config.js` 的 `MAX_USAGE_IDS`）

### GET /v1/quota?token=...
只读查询，App 启动时刷新剩余次数并与本地对账。

### 可选账号接口

卡密不依赖账号；账号只解决「换设备把次数带过去」这一件事。

#### POST /v1/auth/send-code
```json
{ "email": "buyer@example.com" }
```
`{ "ok": true, "expiresIn": 300, "dev": true, "devCode": "123456" }`

- 同一邮箱 60 秒冷却、每天上限 20 次、验证码 5 分钟有效、最多试错 5 次
- **没配 SMTP 时 `dev` 为 true 并直接返回 `devCode`**，生产环境务必配好 SMTP，否则验证码只在服务端日志里

#### POST /v1/auth/verify
```json
{ "email": "buyer@example.com", "code": "123456" }
```
返回 `accountToken`（30 天）。首次验证即建账号，没有单独注册步骤。

#### POST /v1/account/bind
```json
{ "token": "卡密 token", "accountToken": "账号 token" }
```
把当前卡密挂到该邮箱上。卡密已绑其他邮箱返回 409。

#### POST /v1/account/restore
```json
{ "accountToken": "...", "deviceId": "新设备" }
```
在新设备取回账号名下有效的卡密，返回新的卡密 token。**更新 deviceId 但不计换绑次数**。

### GET /v1/geo/search?kw=天安门&bound=&count=8
地名搜索，**不需要卡密**（未激活用户也应能先找地方再决定买不买）。

```json
{ "ok": true, "count": 142, "pois": [{ "name": "天安门广场", "address": "长安街", "lon": 116.391358, "lat": 39.904966 }] }
```

- `bound` 是地图视野 `minLon,minLat,maxLon,maxLat`，不传时兜底全国 `73,3,136,54`。
  **天地图这个参数是必填的，缺了直接 400**，所以没传给服务端也得补上。
- 结果缓存 5 分钟；坐标缺失或为 0 的 POI 会被丢掉（否则地图会飞到几内亚湾）。

### GET /v1/geo/reverse?lon=116.397403&lat=39.937449
逆地理编码。返回 `address`（完整地址）和 `short`（短标签，适合放在卡片上）。

```json
{ "ok": true, "address": "北京市东城区交道口街道南锣鼓巷81号", "short": "东城区南锣鼓巷81号" }
```

### 天地图 Key

`src/geo.js` 按顺序取：`.env` 的 `TIANDITU_KEY` → 工程根目录 `local.properties` 的 `tianditu.key`。
Key 只在服务端，不下发到客户端。

Key 是「浏览器端」类型时必须带 Referer，`callTdt()` 已统一补上；
换成「服务端」类型后带着也无害，代码不用动。

```bash
# 快速验证
curl "http://127.0.0.1:8787/v1/geo/search?kw=天安门&count=3"
```

## 后台接口

全部挂在 `/v1/admin`，除 `login` 外都要 `Authorization: Bearer <token>`（12 小时有效）。

| 方法 | 路径 | 作用 |
|---|---|---|
| POST | `/login` | 密码换 token |
| GET | `/me` | 校验登录状态 |
| GET | `/stats` | 看板数据：总量、今日、7 日趋势、套餐分布、临期 |
| GET | `/plans` | 全部套餐（含停用）+ 生成量/激活量 |
| POST | `/plans` | 新建套餐 |
| PUT | `/plans/:id` | 改套餐（价格、次数、期限、启用、主推） |
| DELETE | `/plans/:id` | 删除（名下有卡密则 409） |
| POST | `/plans/reorder` | `{ ids: [...] }` 调整展示顺序 |
| GET | `/codes` | 列表：`q` `planId` `status` `batchId` `page` `size` |
| POST | `/codes` | 生成：`{ planId, count, note }`，单次上限 2000 |
| POST | `/codes/:code/unbind` | 解绑设备（清绑定 + 换绑次数归零，不动次数与到期） |
| DELETE | `/codes/:code` | 删除单张 |
| POST | `/codes/bulk` | 批量删除 `{ codes, action: delete }`（其他动作已关闭） |
| GET | `/codes/export` | 按当前筛选导出 CSV（带 BOM） |
| GET | `/batches` | 批次聚合 |
| GET | `/audit` | 最近操作日志 |

失败统一 `{ ok: false, message }`。

## 计次规则

| 场景 | 是否扣次 |
|---|---|
| 首次开始模拟 | ✅ 本地扣 1 次 |
| 停止后 30 分钟内重开（同 session） | ❌ 不扣 |
| 停止后超过 30 分钟再开 | ✅ 扣 1 次 |
| 服务端不可达 | ✅ 本地扣次，联网后 `/sync` 补报 |

## 发卡与对账

**后台发卡**：卡密管理 → 生成卡密 → 选套餐、填数量、写批次备注 → 复制全部或下载 CSV。

**命令行发卡**（适合脚本化）：

```bash
npm run gen -- trial 50
npm run gen -- month 100
npm run gen -- year 30
```

导出的 CSV 直接导入发卡平台（面包多 / 爱发电 / 卡密网），平台付款后自动把卡密发给买家。三种分发方式：

| 方式 | 成本 | 适合 |
|---|---|---|
| 人工发卡 | 0 | 初期，一天几十单 |
| 第三方发卡平台 | 抽成 3–8% | 无营业执照 |
| 自建收银台 + 商户号 | 需企业/个体户资质 | 长期规模化 |

## 安装包发布

后台左侧「版本发布」可直接上传 APK；也支持命令行：

```bash
TOKEN=$(curl -s -X POST http://127.0.0.1:8787/v1/admin/login \
  -H 'Content-Type: application/json' -d '{"password":"<后台密码>"}' \
  | node -pe 'JSON.parse(require("fs").readFileSync(0)).token')

curl -X POST "http://127.0.0.1:8787/v1/admin/releases?name=0.8.0&code=16&notes=修了X" \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/octet-stream' \
  --data-binary @app-release.apk
```

| 接口 | 鉴权 | 用途 |
|---|---|---|
| `POST /v1/admin/releases?name=&code=&notes=` | 后台 | 上传，body 为 APK 原始字节 |
| `GET /v1/admin/releases` | 后台 | 版本列表 |
| `DELETE /v1/admin/releases/:id` | 后台 | 删除版本与文件 |
| `GET /v1/app/latest?current=15` | 无 | 客户端查更新，返回 `hasUpdate` |
| `GET /v1/app/download/:id` | 无 | 下载 APK |

文件落在 `data/apk/`，索引 `data/releases.json`。启动时会清掉索引里没有的孤儿文件。

### nginx 必须放开两个限制

```nginx
client_max_body_size 200m;            # 否则上传 413
proxy_read_timeout 300s;              # 大包上传/下载容易超时
```

`/v1/app/download/` 是公开路径，不需要鉴权，方便直接发链接给人装。

---

## 部署

```bash
# pm2
npm i -g pm2
pm2 start src/index.js --name locator-license
pm2 save

# 或 Docker
docker run -d --name license \
  -p 8787:8787 \
  -e SESSION_SECRET=<随机长串> \
  -e ADMIN_PASSWORD=<后台密码> \
  -e SMTP_HOST=smtp.qq.com \
  -e SMTP_PORT=465 \
  -e SMTP_USER=you@qq.com \
  -e SMTP_PASS=<邮箱授权码，不是登录密码> \
  -e SMTP_FROM="Locator <you@qq.com>" \
  -v /data/locator:/app/data \
  -w /app node:22-alpine \
  sh -c "npm i express@4 nodemailer && node src/index.js"
```

Nginx 反代 + HTTPS，客户端 release 的 `LICENSE_BASE_URL` 指向 `https://license.你的域名/v1`。

## 上线前必做

- [ ] `SESSION_SECRET` 换随机 32 字节：`node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"`
- [ ] `ADMIN_PASSWORD` 改成强密码。后台能发卡、改套餐、删卡密，等于收银台
- [ ] **配 SMTP**（`SMTP_HOST` / `SMTP_PORT` / `SMTP_USER` / `SMTP_PASS` / `SMTP_FROM`）。
      不配的话邮箱验证码只打到日志，接口还会把 `devCode` 回给客户端——生产环境等于没有验证
- [ ] 全站 HTTPS，否则卡密与后台密码明文传输
- [ ] `data/licenses.json` 与 `data/accounts.json` 定期备份
- [ ] 后台建议只对内网/固定 IP 开放（nginx `allow`/`deny` 或独立子域 + Basic Auth 双层）
- [ ] 限流按需再收：默认 120 次/分钟/IP，`geo/search` 40、`geo/reverse` 60、`geo/geocode` 30，
      全站上游预算 300 次/分钟（`GEO_UPSTREAM_PER_MIN`）；再叠一层 nginx `limit_req` 更稳

## 限流

| 位置 | 配额 | 目的 |
|---|---|---|
| `/v1/*` 默认 | 120 次/分钟/IP/路径 | 防卡密爆破与单机刷接口 |
| `/v1/auth/send-code` | 5 次/分钟/IP | 防邮件轰炸 |
| `/v1/auth/verify` | 10 次/分钟/IP | 防验证码穷举 |
| `/v1/geo/search` | 40 次/分钟/IP | 搜索随输入触发，留余量 |
| `/v1/geo/reverse` | 60 次/分钟/IP | 逆地理调用密集 |
| `/v1/geo/geocode` | 30 次/分钟/IP | IP 兜底定位，低频 |
| `/v1/admin/login` | 20 次/分钟/IP | 叠在「密码错 8 次锁 10 分钟」之上 |
| 天地图上游 | 300 次/分钟（全局） | 保护免费 Key，被刷光则全体不可用 |

响应头带 `X-RateLimit-Limit` / `Remaining` / `Reset`，超限返回 429 与 `Retry-After`；
上游预算耗尽返回 503 + `UPSTREAM_BUDGET`（客户端应退避，而不是当成查询失败）。
`/health` 里的 `geoBudget` 可以看到当前分钟已用额度。

## 已知限制

**本地扣次是「信任设备」模型。** 额度存在客户端 Keystore 加密的 Vault 里，改文件会让 GCM 校验失败（按未激活处理）；但 root 设备 hook 进程仍可直接调用解密接口。真正的账在服务端，本地只是缓存与离线缓冲，单卡密额度上限 100 次，绕过的收益远低于成本。

**换机规则**：未绑邮箱自助换绑 1 次，用完需人工解绑（后台卡密详情可一键解绑，不动次数与到期）；绑了邮箱用验证码在新设备找回，不计换绑。

**单进程文件存储。** 多实例部署会各写各的 JSON，必须换 MySQL/Redis 后再横向扩容。

**限流是进程内的。** 多实例部署后各算各的，需要把 `rate-limit.js` 里的 Map 换成 Redis。
