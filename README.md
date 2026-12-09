# Locator

Android 位置模拟工具（免 root，官方 Mock Provider 路线）。面向应用开发联调与自有设备的位置测试场景。

> 当前进度：**M2 搜索完成**，已在 Redmi K30 5G（Android 12 / MIUI 13）真机跑通全链路：
> 地图出图 → 地名搜索 → 选点 → 三 provider 注入 → 系统定位被改写。

## 状态

| 模块 | 状态 |
|---|---|
| 工程骨架 / Gradle 配置 | ✅ |
| Compose 主题（16px 圆角令牌） | ✅ |
| 地图页（MapLibre GL 原生 + 天地图 raster 源） | ✅ 真机出图 |
| 地图点选 → 坐标回传 | ✅ 真机验证 |
| 三 provider 注入（gps / network / fused） | ✅ 真机验证（dumpsys 实测带 mock 标记） |
| 前台服务 + 1Hz 推送 | ✅ 真机验证 |
| 授权引导页（3 项检测） | ✅ 真机验证 |
| 卡密激活 + 次数核销（服务端） | ✅ 已端到端验证 |
| 离线计次（本地扣 + 异步补报） | ✅ 真机验证（断网也能开始模拟） |
| 配额加密存储（Keystore AES-GCM） | ✅ 真机验证（旧明文已迁移并清除） |
| 可选邮箱账号（绑定 / 换机找回） | ✅ 真机验证（找回不计换绑） |
| 接口分级限流 + 上游预算 | ✅ |
| release 签名与混淆包 | ✅ 已出包，真机激活通过 |
| 线上授权服务 | ✅ 腾讯云轻量，`https://<SERVER_IP>:8443`（自签证书，见 [docs/DEPLOY.md](docs/DEPLOY.md)） |
| 卡密激活页（客户端） | ✅ |
| 网页授权后台（发卡 / 套餐 / 日志） | ✅ |
| 地名搜索（服务端代理 + 逆地理） | ✅ 真机验证 |
| 收藏 / 历史（Room） | ✅ 真机验证 |
| 路线编辑 + 按路线移动 | ✅ 真机验证（三点折线，5 km/h 实测在走） |
| GPX 导入 / 导出 | ✅ 真机验证（导出 3 点后原样导回） |
| 悬浮摇杆交互 | ⬜ 不做（普通用户点地图够用，优先级最低） |
| 国产 ROM 适配矩阵 | ⬜ M4 |

## 环境要求

| 项 | 版本 | 本机实际位置 |
|---|---|---|
| JDK | **17**（AGP 8.7.3 上限 JDK 22） | `C:\dev\tools\jdk-17.0.21.1+2` |
| Android Studio | 2026.2.2（自带 JBR 25） | `C:\Program Files\Android\Android Studio` |
| Android SDK | Platform 35 + Build-Tools 35.0.0 + platform-tools | `C:\Android\Sdk` |
| Gradle | 8.9（wrapper 已生成） | `C:\dev\tools\gradle-8.9` |
| Kotlin | **2.2.21** | 见下方说明 |
| KSP | 2.2.21-2.0.5 | — |
| Room | **2.8.5** | 见下方说明 |
| MapLibre | **11.13.5** | 见下方说明 |

### 三个版本约束，改前先看

**MapLibre 必须留在 11.x。** 13.x 开始官方包是 **Vulkan-only**，强制 OpenGL 会直接抛
`UnsupportedOperationException: This MapLibre Android build supports only VULKAN`；
而在 MIUI 13 / Adreno 620 上 Vulkan 会让 MapView 静默卡死——native 线程已起、`GPU Identifier` 已打印，
但 `getMapAsync` 永远不回调，界面只剩一片底色。11.13.5 是最后的 OpenGL 版本，稳定可用。

**Kotlin 必须 ≥ 2.2。** MapLibre 13.8.0 是用 Kotlin 2.2 编译的，工程若停在 2.0.x，编译会报
`Module was compiled with an incompatible version of Kotlin. The binary version of its metadata is 2.2.0, expected version is 2.0.0`。
（当前用 11.13.5，这条作为升级时的提醒保留。）

**Room 必须 ≥ 2.8。** Room 2.6.1 的注解处理器跑在 KSP2 上会长时间无输出（实测卡死 25 分钟）。
升到 2.8.5 后同样的构建 3 分钟完成。若哪天回退 Room 版本，注意这个坑。

### 为什么不能用 Studio 自带的 JDK

Studio 2026.2 启动要求 JDK 25，其内置 JBR 就是 25。但 `AGP 8.7.3 + Gradle 8.9` 最高只支持到 JDK 22，
用 JBR 25 跑构建会直接报 `Unsupported class file major version 69`。

已做处理：`~/.gradle/gradle.properties` 里写死 `org.gradle.java.home` 指向 JDK 17。
Studio 仍然用 JBR 25 启动（它自己的要求），但把构建交给 JDK 17，无需在 IDE 里手改。

> 换机器时这一条要重建，否则报找不到 JDK。或者在 `Settings → Build Tools → Gradle → Gradle JDK` 里手动选 17。

### 首次打开

1. Studio 首次启动若要求选 SDK，选 **Use existing** 指向 `C:\Android\Sdk`，不要让它重新下载。
2. `File → Open` → 选本目录。`local.properties` 已写好 `sdk.dir`。
3. Sync 完直接 Run。无需配置 Gradle JDK。

### 命令行构建（不依赖 Studio）

```bat
scripts\build.bat          :: Debug APK
scripts\build.bat release  :: Release APK
scripts\install.bat        :: 装到当前连接的设备
```

当前状态：`assembleDebug` 已编译通过，产物 `app/build/outputs/apk/debug/app-debug.apk`（约 40 MB）。
体积大头是 MapLibre 的 native 库；已通过 `abiFilters` 只保留 `arm64-v8a` + `armeabi-v7a`，
砍掉 x86/x86_64（模拟器用不上真机的包，需要时临时加回来）。

## 配置天地图 Key

> ⚠️ **别用 `console.tianditu.gov.cn`**。这个域名已经不存在（权威 DNS 返回 NXDOMAIN），
> 网上绝大多数教程还在引用它。控制台已迁到主站路径下。

正确入口：

| 用途 | 地址 |
|---|---|
| 注册 / 登录 | https://www.tianditu.gov.cn/ |
| 开发者控制台 | https://www.tianditu.gov.cn/center/development/developer |
| 许可说明 | http://lbs.tianditu.gov.cn/authorization/authorization.html |

步骤：

1. 主站注册（手机号 + 邮箱），完成**个人实名认证**——不认证无法创建应用。
2. 进开发者控制台 → 应用管理 → 创建新应用。
3. **应用类型必须选「浏览器端」**。选成服务端或 Android 端，Key 拿来请求瓦片会直接被拒
   （官方已不再支持服务端 Key 用于浏览器端）。
4. 拿到 `tk` 值，写入 `local.properties`（**不要写进 index.html**）：

```properties
tianditu.key=你的32位key
```

构建时由 Gradle 注入 `BuildConfig.TIANDITU_KEY`，`MapLibreView` 在生成 style JSON 时
把 Key 拼进瓦片地址。Key 不落在任何静态资源里。

已实测：矢量底图与注记层均返回 `200 image/png`，但 **必须带 Referer**，否则返回
`{"code":301012,"msg":"权限类型错误","resolve":"Key权限类型为:浏览器端，请使用浏览器访问！"}`。

账号里只有一个「浏览器端」Key 也能跑：`core/net/MapNetwork.kt` 给 MapLibre 的 HTTP 客户端挂了拦截器，
只对 `*.tianditu.gov.cn` 补 `Referer: https://www.tianditu.gov.cn/` 和浏览器 UA。
以后若申请到「服务端」类型 Key，这段照样无害，可以保留。

未配置 Key 时会自动降级到 OSM 调试底图（国内速度慢，仅用于验证流程）。

> 天地图 `_w` 图层是球面墨卡托，与 MapLibre 的 EPSG:3857 一致，
> `TILEMATRIX/TILEROW/TILECOL` 与标准 `z/y/x` 一一对应，直接替换占位符即可，无需投影转换。

## 目录结构

```
Locator/
├─ app/          Android 客户端
├─ admin/        Android 后台 App（独立包名，手机上管卡密）
├─ hookmod/      Xposed 定位注入模块，配合沙盒作用于目标 App
├─ server/       授权与计次服务（Node）+ 网页后台
├─ design/       视觉稿、后台截图、截图脚本
└─ docs/         定价分析、M0 检查清单、进度清单（`PROGRESS.md`）
```

### admin（手机后台 App）

包名 `com.locator.admin`（debug 为 `com.locator.admin.debug`），与客户端分开安装、独立分发。
登录页填服务器地址 + 管理密码，token 存本地，12 小时过期或被服务端拒绝时自动回登录页。

四个页签：概览（指标 / 7 天走势 / 套餐分布 / 即将到期）、卡密（搜索筛选分页、详情查看 + 解绑设备 + 删除、批量删除）、套餐（增删改、排序、启停）、日志（审计时间线）。

CSV 导出只在网页后台提供，App 内不做（手机上导出的文件反而不好处理，留在网页端一键下载更顺）。

套餐新增/编辑走**二级页面**（独立顶栏返回 + 固定底部保存），不用底部弹层：套餐有 6 个字段，弹层里键盘一弹就把字段和保存按钮挤没，手机上得反复往上拖。

```bash
./gradlew :admin:assembleDebug        # 产物 admin/build/outputs/apk/debug/
```

服务器地址默认取构建机局域网 IP（与 app 同一套探测逻辑，可用 `local.properties` 的 `server.host` 覆盖），登录时可手改，所以换环境不用重新打包。

### app

```
app/src/main/java/com/locator/app/
├─ MainActivity.kt                 入口 + 三 tab 导航（应用/定位/设置）
├─ LocatorApp.kt                   Application：沙盒内核初始化
├─ core/
│  ├─ sandbox/SandboxEngine.kt     沙盒唯一出口：装/卸/启动/下发坐标
│  ├─ sandbox/LocatorClientConfiguration.kt  宿主包名与伪装开关
│  ├─ geo/Geo.kt                   距离/方位/移动 + GCJ-02 ⇄ WGS-84
│  ├─ license/License.kt           激活、本地扣次、异步补报、账号绑定
│  ├─ license/SecureStore.kt       Keystore AES-GCM 加密的本地授权状态
│  ├─ route/GpxCodec.kt            GPX 解析/生成 + 路线点串编解码
│  ├─ mock/MockProviderController.kt  三 provider 注册与注入
│  ├─ mock/TrackEngine.kt          静止/路线状态机 + 微漂移
│  ├─ mock/LocationPushService.kt  前台服务 + MockState
│  └─ net/MapNetwork.kt            地图瓦片补 Referer（天地图 Key 校验）
│     net/GeoApi.kt                地名搜索 / 逆地理客户端
├─ data/db/AppDatabase.kt          Room（收藏 / 历史 / 路线）
├─ overlay/JoystickService.kt      悬浮层骨架（暂不启用）
└─ ui/
   ├─ theme/Theme.kt               颜色/字体/16px 圆角令牌
   ├─ map/MapLibreView.kt          MapLibre 原生地图 + 点选与路线图层
   ├─ sandbox/SandboxAppsScreen.kt  沙盒应用列表（首页）
   ├─ sandbox/AppPickerScreen.kt    从系统应用里挑一个加入沙盒
   ├─ sandbox/TargetScreen.kt       定位：选点 + 下发
   ├─ sandbox/SettingsScreen.kt     设置：激活 / 权限 / 关于
   ├─ map/MapScreen.kt             完整地图（搜索、路线、摇杆），二级入口
   ├─ license/ActivateScreen.kt    卡密激活页（含邮箱区块）
   ├─ license/AccountScreen.kt     绑定邮箱 / 换机找回
   ├─ place/PlacesScreen.kt        收藏与历史
   ├─ route/RoutesScreen.kt        路线列表（含 GPX 导入）
   ├─ route/RouteEditScreen.kt     路线编辑（地图加点、速度、循环）
   └─ onboarding/PermissionScreen.kt  授权引导
```

## 授权与计次

| 项 | 说明 |
|---|---|
| 模式 | 卡密（一码一设备）；邮箱是**可选**增强，不绑定也能完整使用 |
| 计次 | 本地扣次立即放行，usageId 进加密队列，联网后批量补报 |
| 离线 | 无网可正常开始模拟；恢复网络后自动补报并对账 |
| 幂等 | 服务端按 usageId 去重，重传不会多扣 |
| 会话复用 | 停止后 30 分钟内重开不重复扣次（本地与服务端同口径） |
| 存储 | 本地授权状态用 Keystore AES-256-GCM 加密，改文件只会解不开 |
| 设备绑定 | 未绑邮箱：自助换绑 1 次；绑了邮箱：换机用邮箱找回，不计换绑 |
| 套餐 | 后台可配，改价改次数实时生效（`server/data/plans.json`） |
| 激活页 | 未激活只显示输入框（不摆价目表，避免被当成选套餐）；激活后展示套餐名、剩余/总次数、有效期、绑定设备、卡密后四位、邮箱状态 |
| 调试 | Debug 默认 `SKIP_LICENSE=true`；要验收计次流程在 `local.properties` 写 `skipLicense=false` |

### 为什么是「本地扣次」

原来每次开始模拟都要先打 `/consume`，网络一断就彻底用不了——高铁、地下车库、电梯里恰恰是付费用户的真实场景。现在：

1. `License.consume()` 只在本地判断额度与有效期，扣完立刻返回，**不等待网络**
2. 扣次同时生成一个 `usageId` 存进加密队列
3. 后台异步 `POST /sync` 批量上报，服务端按 `usageId` 去重
4. 队列清空后拉 `/quota` 对账，服务端数字覆盖本地

代价是本地理论上可以说谎（改剩余次数），所以额度存在 Keystore 加密的 Vault 里：
改文件只会让 GCM 校验失败、按未激活处理。真要绕过得 hook 进程，成本远高于卡密本身。

### 可选邮箱账号

- 入口在激活页的「邮箱」卡片，是否绑定完全自愿
- 绑定后：换手机或重装，用邮箱验证码登录就能把剩余次数接到新设备，**不消耗换绑次数**
- 没绑邮箱：仍是一码一设备，换机走原来的 1 次自助换绑
- 已绑邮箱的卡密只认该账号，别的设备拿卡密号也激活不了（防止卡密泄露被人领走）

验证码走 SMTP（`.env` 配 `SMTP_HOST` 等）；**没配 SMTP 时是开发模式**，验证码打到服务端日志并直接显示在 App 界面上，方便联调。

### release 签名与发版

签名凭据只放 `local.properties`（已 gitignore），keystore 在 `app/keystore/`（同样被忽略）。

```properties
release.storeFile=app/keystore/locator-release.jks
release.storePassword=...
release.keyAlias=locator
release.keyPassword=...
server.releaseUrl=https://你的域名/v1
```

```bash
./gradlew :app:assembleRelease
```

- keystore **务必离线备份**，丢了就无法给已发布的 App 做覆盖升级
- release 强制 HTTPS：`network_security_config.xml` 只放行 127.0.0.1 / localhost / 10.0.2.2，局域网 IP 会被明文策略拦掉（debug 单独放开）
- 每次发版必须递增 `versionCode`，否则装不上

服务端启动：

```bash
cd server && npm install && npm start
```

启动后打开 `http://127.0.0.1:8787/admin/` 进后台发卡，默认密码 `<removed-default-pwd>`（上线前必须在 `.env` 改 `ADMIN_PASSWORD`）。

客户端地址在 `app/build.gradle.kts` 的 `LICENSE_BASE_URL`：
- debug 为 `http://<开发机局域网IP>:8787/v1`，**编译时自动探测**本机 IPv4
- release 读 `local.properties` 的 `server.releaseUrl`，未配置时回落到占位域名

### 真机连服务端：走局域网，不要用 adb reverse

早期用 `adb reverse tcp:8787 tcp:8787` 把电脑端口映射到手机，这个方案不靠谱：
**每次重新安装 App、拔插 USB、adb server 重启，隧道都会静默失效**，
而且断了以后没有任何提示，表现只是搜索失败、卡密报连不上，很难当场看出原因。

现在改成手机通过 WiFi 直连开发机的局域网 IP，装完就能用，不依赖 USB。

IP 由 `app/build.gradle.kts` 在编译时自动挑（优先 `192.168.`，跳过 docker/vEthernet 虚拟网卡）。
多网卡挑错时，在 `local.properties` 加一行手动指定，然后重新编译：

```properties
server.host=192.168.1.224
```

前提是**手机和电脑在同一网段**，且电脑防火墙放行 8787。

排查顺序：
1. 电脑上 `curl http://127.0.0.1:8787/health` 有没有响应
2. 手机浏览器打开 `http://<电脑IP>:8787/health`
3. 都不行再看防火墙和「手机是否连的同一个 WiFi」

明文 HTTP 在 **debug 包整体放开**（`src/debug/res/xml/network_security_config.xml`），
因为局域网 IP 会随 DHCP 变，没法写死白名单；release 包用 `src/main` 下的严格配置，线上仍强制 HTTPS。

## 地名搜索

链路：客户端 → 自己的服务端 → 天地图。Key 不下发到 APK，服务端做 5 分钟缓存和参数兜底。

| 接口 | 说明 |
|---|---|
| `GET /v1/geo/search?kw=天安门&bound=…&count=8` | 地名搜索，返回 `name / address / lon / lat` 与 `scope` |
| `GET /v1/geo/reverse?lon=116.39&lat=39.9` | 逆地理，返回 `address`（完整）与 `short`（短标签） |
| `GET /v1/geo/geocode?kw=广州市` | 正向地理编码，地名 → 坐标，给 IP 粗定位兜底用 |

两个接口都**不需要卡密**——没激活的用户也应该能先找地方看看值不值得买。

服务端 Key 来源按顺序取：

1. `server/.env` 的 `TIANDITU_KEY`
2. 回退读工程根目录 `local.properties` 的 `tianditu.key`（本地开发免两处维护）

### mapBound 是硬过滤，不是排序偏好（踩过的坑）

`mapBound` 是必填参数，缺了直接 400。更要命的是它的语义：
**视野外的 POI 会被直接过滤掉**，而且 `count` 仍可能返回全国总数、`pois` 却是空数组。

实测「江湾商业中心」：

| 传入视野 | count | 实际返回 |
|---|---|---|
| 广州 `113.1,22.9,113.5,23.3` | 82 | 首条就是广州沿江中路那家 |
| 北京 `116.0,39.7,116.7,40.1` | 93 | **空** |
| 不传（全国兜底） | 93 | 温州、广州等多条 |

所以客户端一开始不传视野，用户把地图挪到外地时就会「明明有这个地名却搜不到」。
现在的处理是：客户端传当前视野 → 服务端发现结果为空就**自动回退全国重搜**，
并在响应里用 `scope: local | national` 告诉客户端这批结果来自哪个范围，
UI 在 `national` 时顶部提示「当前地图范围没找到，以下为全国结果」。

### 客户端交互

- 搜索框聚焦且为空 → 列出热门城市，省得对着空面板发呆
- 输入 ≥2 字停顿 400ms 触发搜索（防抖，避免逐字打请求）
- 输入框可直接粘贴坐标，`纬度,经度` 或 `经度,纬度` 都能识别（按数值范围反推）
- 结果带**距当前镜头中心的距离**——同名地点（各地都有「江湾商业中心」）靠这个才分得清
- 选点后：命中 POI 就用 POI 名，点地图则调逆地理换成具体地名
- 网络异常时给中文提示而不是 okhttp 原始英文串

## 定位到我的位置

右侧定位按钮取设备当前位置，成功后地图飞到该点并打一个绿色「我的位置」标记（与模拟目标点的蓝色标记分图层）。

取点顺序：

1. 系统定位缓存（30 分钟内，且**过滤 mock 标记**——否则模拟停止后会被带回模拟点）
2. 实时定位：同时订阅 gps / network / fused / passive，哪个先回调用哪个，6 秒超时
3. 设备定位拿不到 → IP 粗定位：`myip.ipip.net` 取「省 市」→ 服务端 `/v1/geo/geocode` 换坐标

为什么需要第 3 步：国内 ROM 的 `network` provider 普遍指向 GMS，室内时 `gps / network / fused` 全部拿不到点，
只有权限没有信号。IP 兜底精度是**城市级（误差几十公里）**，所以 UI 上会明确提示「网络粗定位」，
避免用户误以为是精确定位。

## 收藏 / 历史 / 路线

三个功能合起来解决「位置怎么选、怎么动」。

### 收藏与历史

入口在地图右侧的书签图标，两个页签共用一页：

| | 写入方式 | 用途 | 上限 |
|---|---|---|---|
| 收藏 | 手动点底部卡片的星标 | 长期保存常用点 | 不限 |
| 历史 | 选点 / 搜索 / 坐标输入自动记 | 找回刚才看过的地方 | 200 条，超出裁最旧 |

同一个位置 5 米内不重复记历史，避免来回点把列表刷满。点条目回地图并自动定位。

### 路线

- **编辑**：路线页 → 新建 → 在地图上依次点，实时连成折线；点列表可单删，也能整体撤销
- **参数**：速度四档（散步 3 / 步行 5 / 跑步 10 / 骑行 20 km/h）、是否循环
- **播放**：点「开始模拟这条路线」交给前台服务，位置按 1Hz 沿折线插值移动，速度写进 `Location.speed`，方位角按线段方向算
- **交互取舍**：不做拖拽排序。手机上拖地图上的点几乎对不准，而模拟路线本来允许绕路和重复点，「点错撤销、点漏补一个」更实际

路线点用 `lat,lon;lat,lon` 的字符串存在 `routes.points` 里，读写比开关联表简单，也方便和 GPX 直接互转。

### GPX

- **导入**：路线页右上「导入 GPX」，走系统文件选择器，解析 `trkpt` / `rtept`，取 `<trk><name>` 作路线名
- **导出**：编辑页右上下载图标，走系统「保存到」，文件名取路线名
- 单条最多 2000 点；解析用系统自带的 `XmlPullParser`，不引第三方库
- 导出不写 `<time>`：模拟轨迹没有真实时间戳，写了反而会被当成数据源

### 为什么不做悬浮摇杆

摇杆主要方便开发者边操作目标 App 边微调位置，普通用户点地图就够。它要悬浮窗权限、各家 ROM 限制不一、还容易挡住目标 App 的按钮，投入产出不划算，这一版直接砍掉（`JoystickService.kt` 骨架保留，未启用）。

## 授权后台

两种入口，同一套 `/v1/admin` 接口：

| 入口 | 适用场景 |
|---|---|
| 手机 App（`:admin`） | 在外面随时发卡、查用量、删卡密 |
| 网页 `/admin/` | 电脑上批量操作、看大表格 |

网页版：浏览器打开 `/admin/`，密码登录后四个页面：

| 页面 | 能做什么 |
|---|---|
| 概览 | 卡密总量、今日激活/核销、7 日趋势、套餐分布、7 天内到期 |
| 卡密管理 | 按套餐/状态/批次筛选、生成、复制、解绑设备、批量删除、导出 CSV |
| 套餐配置 | 增删改套餐（价格 / 次数 / 有效期 / 副标题 / 主推 / 停用）、排序，实时生效 |
| 操作日志 | 发卡、改套餐、删卡密等敏感操作的审计流水（含 IP） |

![后台概览](design/shots/admin-dashboard.png)

![卡密管理](design/shots/admin-codes.png)

设计上的几个决定：

- **卡密生成时快照套餐**（次数/期限/价格写进卡密本身）。之后调价、改套餐、停用套餐都不影响已售卡密，避免用户权益被运营改动带崩。
- **卡密生成后不可改**：不提供改次数、改到期、改备注、禁用启用。卡密是交易凭证，后台一改，用户端的账就对不上；发错了只能删掉重发，需要补量就走「删旧发新」。
- **唯一例外是解绑设备**：只清掉绑定关系并归零换绑次数，不动次数和到期，等于给客服留一个换机兜底。
- **删除套餐有硬约束**：名下还有卡密就不让删，只能停用。防止误删导致 `planId` 悬空。
- **卡密不受套餐顺序影响**，排序只决定 App 里的展示顺序。

## 三个必须知道的实现细节

1. **必须同时注册 gps / network / fused**。只注册 `gps` 时，使用 FusedLocationProvider（多数现代 App）拿不到模拟位置。
2. **每条 Location 必须带 `satellites` extras**。高德/百度/腾讯 SDK 会把缺少卫星数的「GPS 定位」判为伪造并直接丢弃，表现为「模拟中但地图不动」。
3. **静止态也叠加 1.2m 微漂移**。恒定坐标会被轨迹一致性分析识别，真实 GPS 静止时不会完全不动。

## 能力上限

分两条路线，上限完全不同：

**路线 A：系统 mock provider（`app/` 默认能力）**

- `Location.isFromMockProvider()` 恒为 `true`，免 root 下无法抹除。
- 无法屏蔽 WiFi / 基站反查。
- 有检测的 App 会识别。适合开发测试、位置演示，不承诺反检测。

**路线 B：内嵌沙盒（下文「沙盒方案」）**

- 目标 App 跑在沙盒进程内，坐标在 `ILocationManager` 层被替换，
  生成的 Location **不调 `setMock()`**，`isFromMockProvider` 为 false。
- WiFi 扫描列表与基站信息已被拦截，SDK 无法上传环境指纹反查。
- 仍突破不了的一层：`/proc/self/maps`、多开扫描、ptrace 检测在 native 层，
  免 root 无解；且沙盒本身会被自研反作弊识别（另行讨论）。
- 用途边界不变：不上架应用商店，不做专门骗过某公司考勤系统的对抗模块。

---

## 沙盒方案（内嵌 BlackBox 内核）

官方 mock provider 的上限很硬：微信、大众点评这类用自家定位 SDK 的 App 会直接忽略系统 mock。
要让它们读到假坐标，只能让目标 App 在**沙盒**里运行。

**当前架构：BlackBox 内核直接编进 `app/`，Locator 自己就是沙盒宿主。** 只装一个 APK。

| | 旧方案（已弃用） | 现方案 |
|---|---|---|
| 宿主 | 另装 BlackBox 官方 APK | `app/` 自身 |
| 定位改写 | 独立 Xposed 模块 `hookmod` | Bcore 的 fake 层（binder 代理） |
| 需要 Xposed | 是 | 否 |
| 用户装几个 APK | 3（Locator + BlackBox + 模块） | 1 |

### 模块关系

```
app/            宿主。Application.attachBaseContext 里接管 AMS/PMS
└─ 依赖 Bcore/  沙盒内核：虚拟 PM/AMS、ProxyActivity、fake service、pine hook
   ├─ black-fake/    各系统服务的 binder 代理（定位、WiFi、基站、电话…）
   ├─ black-hook/    pine 的 Java hook 框架
   ├─ pine-*         native inline hook
   └─ android-mirror/  系统隐藏类的编译期镜像
```

### 初始化（顺序不可调换）

```kotlin
override fun attachBaseContext(base: Context) {
    super.attachBaseContext(base)
    BlackBoxCore.get().doAttachBaseContext(base, LocatorClientConfiguration(base))
}

override fun onCreate() {
    super.onCreate()
    BlackBoxCore.get().doCreate()   // 依赖 attach 阶段建立的 ServiceManager
    // 之后才是业务初始化（MapLibre / 网络 / 授权）
}
```

`BlackBoxCore` 用 `processName == hostPkg` 判定宿主，所以**必须**在主进程调用，
且 `getHostPackageName()` 要返回 `ctx.packageName`（debug 带 `.debug` 后缀，写死会失配）。

### 调用入口

UI 只依赖 `core/sandbox/SandboxEngine.kt`，不要直接碰 Bcore：

| 方法 | 作用 |
|---|---|
| `listSandboxApps()` / `listInstallable(ctx)` | 沙盒内 / 可加入的应用 |
| `install(pkg)` / `uninstall(pkg)` | 装进沙盒（返回 null 表示成功） |
| `launch(pkg)` | 启动目标 App |
| `setTarget(lat, lon, pkg?)` | 虚拟定位。`pkg` 为 null 则全局生效 |

### 已验证（真机 Redmi K30 5G / Android 12）

```
LocatorSandbox: host=com.locator.app.debug uid=13216 sandboxApps=1 target=(39.908722, 116.397499)
LocatorSandbox:   com.dianping.v1 pattern=1        ← GLOBAL_MODE
LocatorLoc: getLastLocation pkg=com.dianping.v1 -> BLocation{39.908722, 116.397499}
LocatorLoc: getScanResults cleared
LocatorLoc: getAllCellInfo masked
```

大众点评装进沙盒后可正常启动、渲染，三个定位通道（系统定位 / WiFi / 基站）全部被接管。

**注意：点评首页显示的城市是「用户选择的浏览城市」，不等于实时定位。**
判断定位是否生效一律以 `LocatorLoc` 日志为准。日志默认关闭，先开：

```bash
adb shell setprop log.tag.LocatorLoc DEBUG
```

### 0.7.4 修复（2026-12-07，vivo V2171A / Android 15 实测）

Android 15 上暴露的三个问题，本轮全部修掉：

1. **真根因：沙盒子进程把主进程的测试 provider 删了**。目标 App 在沙盒里每次拉起新进程（点评的 `:p0` / `:dppushservice` / `:push` 都算），都会跑一遍宿主 `LocatorApp.onCreate()`；里面的 `MockProviderController(this).cleanupStale()` 用的是新实例（`registered` 为空），于是把主进程刚注册的 gps / network / fused 三个 test provider 全部 `removeTestProvider`。之后主进程 `setTestProviderLocation` 每秒报 `xxx provider is not a test provider`，连续 5 次触发 `LocationPushService.shutdown()` → `clearTarget()` → 沙盒里 pattern 归零，点评随即退回真实定位。现在 `cleanupStale()` 只在宿主主进程执行（`Application.getProcessName() == packageName`）。
2. **系统 mock 与沙盒通道解耦**：系统 mock 起不来、或推送连续失败时，只要沙盒里还有 App，就降级为「仅沙盒」继续跑，不再 `shutdown()` + `clearTarget()` 把沙盒配置一起带走。
3. **定位请求按描述符找 listener**：`requestLocationUpdates` / `removeUpdates` 原来只认 `args[1]`，但 Android 12+ 的 AIDL 是 `(provider, minTime, minDistance, listener, pkg, tag)`，主流 SDK 的请求全被漏掉。现在扫参数里的 `android.location.ILocationListener`，并补了 `getCurrentLocation` 一次性取点注入。
4. **点评认为没有定位权限，压根不请求定位**：`IPackageManagerProxy` 的 `checkPermission` / `checkSelfPermission` 对 `ACCESS_FINE/COARSE/BACKGROUND_LOCATION` 改为按宿主授权结果返回（虚拟包名在系统侧查不到）；`isProviderEnabledForUser` 不再只认 `gps`，`gps / network / fused / passive` 在模拟开启时都报可用；`isLocationEnabledForUser` 同样返回 `true`。
5. **回调只走 `:black` 跨进程转发**：`requestLocationUpdates` 命中后，除注册服务端轮询外，还在目标进程内立即回一次坐标，并 1Hz 本地轮询（路线模式也能持续更新），`removeUpdates` 时停止。
6. **地图页报「网络信号不好」**：宿主清单缺 `ACCESS_WIFI_STATE / CHANGE_WIFI_STATE / READ_PHONE_STATE`，高德/点评的网络状态检查在沙盒里按宿主 uid 查会得到 DENIED。已在 `AndroidManifest.xml` 补上（都是 normal 权限，装上即授予）。

回归时看两行日志即可：

```
D/BLocationManager: isFakeLocationEnable pkg=com.dianping.v1 userId=0 pattern=1
D/MockProvider: verify: providers=3 readable=3 accepted=3
```

**仍未解决（0.7.4 遗留）**：点评首页仍显示「上海」+「打开定位」横幅，地图页仍会出网络异常空态。实测点评主进程只反复调 `isProviderEnabled("gps")`，之后不再发起任何系统定位请求（`requestLocationUpdates` / `getLastKnownLocation` / `getCurrentLocation` 一次都没命中），说明它走的是美团自有的 WiFi/基站定位引擎，需要在沙盒侧伪造 `WifiManager.getScanResults` / `TelephonyManager.getCellLocation` 才能喂饱它，这条留到 0.7.5。

### 0.7.5 调查：点评在沙盒里「点哪都闪回首页」（未闭环）

现象：首页能进，点商户/分类/笔记一律闪一下回到首页。反编译点评（`base.apk` 13 个 dex）+ 真机日志定位到三层，前两层已修，第三层未解。

跳转链路（`startActivityLocked` 日志可复现）：

```
startActivityLocked: ArbiterLoadingActivity
onActivityCreated     → onFinishActivity     ← onCreate 里直接 finish
onActivityResumed     → NovaMainActivity     ← 退回首页，~150ms 一轮
```

| 层 | 原因 | 状态 |
|---|---|---|
| Instrumentation 冲突 | 美团 `MTInstrumentation` 与 Bcore 的 `AppInstrumentation` 叠加，`Robust PatchProxy.isSupport` 取不到补丁数组，`Attempt to get length of null array` 刷屏 | **已消除**，NPE 归零 |
| `intentKey` 校验 | 占位页 `h.b()` = `TextUtils.equals(e.b(ctx), intent.getStringExtra("intentKey"))`；`e.b()` 的值存在 CIPStorage（多进程共享存储），沙盒里各进程读不到同一份 → 各自生成 UUID → 永不相等 | **已补**：`RouterCompat.pinRouterKey()` 在 Application 创建前把 `com.sankuai.meituan.router.e` 的 `static volatile String` 钉成固定值；`ensureRouterKey()` 在 `ActivityStack` 补同一个值 |
| `:k:i:r:` 路由标识 | 占位页拿 `intent.getStringExtra(":k:i:r:")` 找 `PageRouteHandler`，沙盒里该 extra 缺失 → `f.d(null)` 返回 null → `finish()` | **未解** |

沙盒里实际收到的 extras（`ActivityStack` 临时打印所得）：

```
[router_refurl_key, com.meituan.weaver.ffp_trace_id, inner_jump, launchRefer,
 cold_launch, log_event, router_page_from, m_intent_processed, d_intent_processed]
intentKey=null  kir=null  changed=false  data=null
```

`router_page_from` 有值说明路由 API 走到了 `h.m()`，但写 `:k:i:r:` 的 `f.dispatch2PageRouteHandler()` 没走到。再往下是点评插件化容器/路由表的初始化，工作量不可控。

顺带排除的两条路，避免重复投入：

- **系统级 mock 对点评无效**。test provider 的位置带 `mock` 标志，系统层 `verify: providers=3 readable=3 accepted=3` 通过、`dumpsys location` 也是目标点，但点评整条链路 0 次定位请求（城市/附近全用本地缓存），且代码里有 `isFromMockProvider` 检测（`LightLocateManager`）。要骗过它只能靠沙盒在 `ILocationManager` 层替换。
- **市面上的「考勤定位神器」不是第三条路**。反编译确认是天御加固（`com.tianyu.util.DtcLoader` + `com.stub.StubApp`，代码在 `assets/.jgapp`），资源为高德导航 SDK，本质仍是系统 mock + 原生运行，同样过不了点评的 mock 检测。

### 修过的内核 bug（上游遗留）

| 位置 | 问题 | 修法 |
|---|---|---|
| `BPackageManager.getLaunchIntentForPackage` | 先查 `CATEGORY_INFO`，被点评的推送过渡页 `HPActivity` 抢占，点开即退回桌面 | 优先用系统 PM 按 launcher 语义解析 |
| `IWifiManagerProxy` | 只伪造当前连接的 APK，`getScanResults` 完全没拦 | 返回空列表 |
| `ITelephonyManagerProxy` | `getAllCellInfo` 返回 `List<BCell>`，与实际签名 `List<CellInfo>` 不符，调用方遍历必崩 | 返回空列表；`getCellLocation` 返回 null |

### 已知限制

- **权限弹窗显示宿主名**。沙盒内 App 请求权限时，系统弹窗写的是「Locator」，不是「大众点评」。
- **目标 App 的次要进程可能读到 `pattern=0`**（如点评 `:dppushservice`）。定位请求发生在主进程，目前不影响结果，但多进程配置同步还需收口。
- **包体积 50MB**（Bcore so + MapLibre）。
- **release 需为 Bcore 加 keep 规则**，否则混淆后沙盒组件反射失败。
- 钉钉 / 企业微信 / 飞书未适配，各有沙盒检测，需逐个验证。

---

## 附：旧方案记录（hookmod，已弃用）

以下内容保留作技术参考。`hookmod` 模块不再需要安装，
其四层 hook 已由 Bcore 的 fake 层覆盖且更底层。

### 为什么是沙盒，不是重打包

| | 重打包（LSPatch） | 沙盒（VirtualApp / BlackBox） |
|---|---|---|
| 目标 APK | 被改写，签名变了 | 原样加载，签名不变 |
| 签名校验 | 直接崩 | 通过 |
| 适用 | 无校验的小 App | 钉钉/企微/点评这类 |

市面上的同类产品（如「考勤定位神器」）也是沙盒：其 Manifest 里的
`com.example.appa.permission.READ_DATA` / `WRITE_DATA` 是 VirtualApp 的专属指纹。

### 环境准备（Android 12 必做）

```bash
# 放开 hidden API 硬拦截。不做这步，目标 App 的 Activity 创建后 100ms 必被系统杀掉，
# 日志表现为 getActivityClientController() (blocked, reflection, denied)
adb shell settings put global hidden_api_policy 1
```

### 部署步骤

1. 装 BlackBox（`top.niunaijun.blackboxa64`，官方 2.1.0），把目标 App 加进沙盒。
2. 编译并安装模块：`./gradlew :hookmod:assembleDebug`，产物约 13 KB。
3. BlackBox → 菜单 → 软件设置 → 开启「启用Xposed框架」→ 模块管理 → 添加 `LocatorHook`。
4. 授权宿主定位权限（沙盒权限独立，只给目标包名不够）：

```bash
adb shell pm grant top.niunaijun.blackboxa64 android.permission.ACCESS_FINE_LOCATION
adb shell pm grant top.niunaijun.blackboxa64 android.permission.READ_EXTERNAL_STORAGE
```

5. 从 BlackBox 启动目标 App，让它跑起来。
6. 打开 Locator 主界面右上角的拼图图标进「沙盒模式」，选点 → 写入配置。

### 沙盒模式（App 内 UI）

主图右上角（设置左边）的拼图图标进入，一页完成三件事：

| 区域 | 内容 |
|---|---|
| 环境检查 | BlackBox / 注入模块 / 所有文件访问权限，三项实时检测，可直接跳授权 |
| 地图 | 点地图选目标位置，蓝色 marker 标记 |
| 目标坐标 | 显示选中值与磁盘当前值，「写入配置」一键下发 |

写入同时走两条路：写 `/sdcard/locator_target.conf`（留档、便于 adb 查看）+ 发广播
`com.locator.app.SET_TARGET`（真正生效的那条）。目标 App 正在运行时**立即生效，不需要重启**。

### 模块做了什么

| 层 | Hook 点 | 作用 |
|---|---|---|
| 位置 | `Location.getLatitude` / `getLongitude` | 全局改写，兜底一切回调，无需包装 LocationListener |
| 标记 | `isFromMockProvider` / `isMock` | 恒 false |
| 网络定位 | `WifiManager.getScanResults` / `TelephonyManager.getAllCellInfo` | 置空，掐断 BSSID + 基站指纹反查 |
| 启动 | `HPActivity.onCreate` | 点评专用入口纠偏，见下 |

### 四个必须知道的坑

**1. BlackBox 解析错 launcher（大众点评专用）**

系统 `resolve-activity` 给的入口是 `.NovaMainActivity`，BlackBox 的
`BPackageManager.getLaunchIntentForPackage` 却返回 `com.dianping.userreach.common.HPActivity`
（推送模块的过渡页）。它自己 `finish()` 后不跳主页，表现就是"点了没反应"。

不改 BlackBox 源码，在目标进程里 hook `HPActivity.onCreate`，延迟 300ms 跳
`NovaMainActivity` 并 finish 自己即可。日志确认：`bounce -> com.dianping.v1.NovaMainActivity`。

**2. 模块装完会出现在沙盒应用列表里**

列表顺序因此变化，`adb input tap` 的固定坐标会点到模块图标上，表现为"模块完全不加载"。
每次操作前重新 `uiautomator dump` 确认坐标。

**3. 沙盒内读不到任何外部文件**

Java `File` 和 `Runtime.exec("cat …")` 实测全部 `exists=false`，连宿主私有目录
`/data/data/top.niunaijun.blackboxa64/files/` 也是 false —— BlackBox 在文件访问层做了路径伪造，
不是简单的 IO 重定向。

所以坐标不能靠共享文件传递。改成广播 `com.locator.app.SET_TARGET`，模块在
`Instrumentation.callApplicationOnCreate` 之后注册动态接收器，收到即改内存值。
文件只作留档，重启后读不到也不影响运行中的下发。

**4. 环境检查误报「未安装」**

Android 11+ 有包可见性限制：Manifest 里不声明 `<queries>`，`getPackageInfo` 直接抛
`NameNotFoundException`，界面会把明明装好的 BlackBox 和模块显示成未安装。
必须显式列出 `top.niunaijun.blackboxa64` 与 `com.locator.hook` 两个包名。

### 已验证（Redmi K30 5G / Android 12 / MIUI 13）

```
[LocatorHook] attach pkg=com.dianping.v1 target=39.908722,116.397499
[LocatorHook] hooks installed
[LocatorHook] config receiver registered
[LocatorHook] bounce -> com.dianping.v1.NovaMainActivity
[LocatorHook] getLastKnownLocation provider=gps     -> 39.908722,116.397499
[LocatorHook] getLastKnownLocation provider=network -> 39.908722,116.397499
[LocatorHook] wifi scan cleared
[LocatorHook] broadcast -> 31.231387616747185,121.47369807386758
[LocatorHook] getLastKnownLocation provider=gps     -> 31.231387616747185,121.47369807386758
```

界面结果：大众点评首页城市由「上海」变「北京」，推荐内容变北新桥 / 王府井银泰 / 四季民福，
距离 930m 亦按新坐标计算。改坐标后走广播下发，目标 App 无需重启即可读到新值。

> 注意：点评首页城市偶尔会显示成运营商出口城市（IP 定位），与 LocationManager 的返回值不一致。
> 这是点评自己的定位策略，不是注入失败 —— 以 hook 日志里 `getLastKnownLocation` 的返回值为准。

### 这套方案的能力边界

- **只覆盖 Java 层。** `/proc/self/maps`、`/proc` 多开扫描、ptrace 检测在 native 层，
  免 root 下无解（竞品为此专门写了 `libtiny_magic.so`）。遇到这类检测只能停。
- **不是"一劳永逸"。** 目标 App 版本更新可能新增检测，需重测并补 hook。
- **沙盒自身可被识别。** 本次点评未触发拦截，但美团系具备环境检测能力，不保证长期可用。
- 钉钉 / 企业微信 / 飞书尚未适配：需补 `TARGETS` 包名，且各有自己的启动流程与安全守护
  （钉钉会向管理端上报设备异常）。

## 里程碑

| 阶段 | 内容 | 状态 |
|---|---|---|
| M0 | 目标机型环境验证（见 `docs/M0-checklist.md`） | 待执行 |
| M1 | 骨架 + 地图点选 + 注入链路 | 完成，真机验证通过 |
| M2 | 搜索 / 收藏 / 历史 / 坐标输入 | 完成 |
| M3 | 路线 + 摇杆 + GPX | 路线与 GPX 完成；摇杆明确不做 |
| M4 | ROM 适配 + 自检 | 待开始 |
| M5 | 签名 / 更新 / 分发 | 签名与混淆包完成；版本检查、分发待做 |
