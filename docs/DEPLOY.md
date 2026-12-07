# 授权服务线上部署（过渡期：IP + 自签 HTTPS）

> 2026-12-02 上线。当前是「公网 IP + 8443 端口 + 自签证书」，App 内置 CA 校验。
> 域名备案后换成正式证书，见文末。

## 服务器

| 项 | 值 |
|---|---|
| 产品 | 腾讯云轻量应用服务器（Lighthouse） |
| 实例 | `<INSTANCE_ID>` / Node.js-jKXp / 广州六区 |
| 规格 | 2C / 2G / 40G SSD，到期 2027-01-02 |
| 系统 | OpenCloudOS 9.2 |
| 公网 IP | <SERVER_IP> |
| **App 接口** | `https://<SERVER_IP>:8443/v1` |
| **网页后台** | `https://<SERVER_IP>:8443/admin/` |
| Node 实际监听 | `127.0.0.1:8787`（不对外，只有 nginx 能访问） |
| 部署目录 | `/opt/locator-license`（属主 `locator`） |
| 日志 | `/var/log/locator-license.log` |
| 配置 | `/opt/locator-license/.env` |
| 数据 | `/opt/locator-license/data`（licenses / events / accounts / plans） |
| 证书 | `/etc/ssl/locator/`（自签 CA + 服务器证书） |

## 请求链路

```
App / 浏览器 --TLS 8443--> nginx --明文 127.0.0.1:8787--> node(locator 用户)
```

nginx 负责 TLS 终止、真实 IP 透传（`X-Real-IP` / `X-Forwarded-For`）。
Node 侧 `trust proxy = loopback`，只采信来自本机 nginx 的转发头，
所以限流按真实 IP 计，客户端伪造 XFF 无效。

## 接入方式（二选一）

**A. SSH**（推荐，密钥已写入服务器 root，密码登录已关闭）

```bash
ssh -i ~/.ssh/<YOUR_SSH_KEY> root@<SERVER_IP>
```

**B. 腾讯云控制台远程命令**（Lighthouse MCP / TAT），适合临时排查。

## 证书

| 项 | 值 |
|---|---|
| CA | `CN=Locator Local CA`，有效期 10 年 |
| 服务器证书 | `CN=<SERVER_IP>`，SAN `IP:<SERVER_IP>`，**2029-03-06 到期** |
| 服务器位置 | `/etc/ssl/locator/{ca.crt,ca.key,server.crt,server.key}`（key 600） |
| 本地备份 | `~/.locator-pki/`（**不在 git 里**，重装机器时用来恢复） |
| App 内置 | `app/src/main/res/raw/locator_ca.pem`、`admin/src/main/res/raw/locator_ca.pem` |

浏览器打开会报「不安全」，因为 CA 不在系统信任列表——这是预期行为，点继续访问即可。
App 不受影响，它内置了这个 CA。

**重新签服务器证书**（CA 不变时，App 不用重打包）：

```bash
cd /etc/ssl/locator
openssl req -newkey rsa:2048 -sha256 -nodes -keyout server.key -out server.csr -subj "/CN=<SERVER_IP>"
printf "subjectAltName=IP:<SERVER_IP>\nbasicConstraints=CA:FALSE\nkeyUsage=digitalSignature,keyEncipherment\nextendedKeyUsage=serverAuth\n" > ext.cnf
openssl x509 -req -in server.csr -CA ca.crt -CAkey ca.key -CAcreateserial -out server.crt -days 825 -sha256 -extfile ext.cnf
chmod 600 server.key
nginx -t && systemctl reload nginx
```

## 常用运维

```bash
systemctl status locator-license nginx      # 状态
systemctl restart locator-license           # 改 .env 或 CLI 发卡后必须执行
tail -f /var/log/locator-license.log
cd /opt/locator-license && node scripts/gen-codes.js month 20
nginx -t && systemctl reload nginx          # 改完 nginx 配置
```

## 更新代码

```bash
cd server && tar czf /tmp/srv.tgz --exclude=node_modules --exclude=data --exclude='.env' .
scp -i ~/.ssh/<YOUR_SSH_KEY> /tmp/srv.tgz root@<SERVER_IP>:/tmp/
ssh -i ~/.ssh/<YOUR_SSH_KEY> root@<SERVER_IP> \
  'tar xzf /tmp/srv.tgz -C /opt/locator-license && cd /opt/locator-license \
   && npm ci --omit=dev && chown -R locator:locator /opt/locator-license \
   && systemctl restart locator-license'
```

**单文件改动时也必须补 `chown locator:locator`**。scp 上来的文件属主是 root，
Node 以 `locator` 身份运行、umask 0077 的文件是 600 root，读不到会直接起不来（`status=203/EXEC`）。

## 已知坑

1. **CLI 发卡后必须重启服务**。卡密在进程内存里，`gen-codes.js` 是独立进程写 `licenses.json`，
   不重启则接口查不到（`CODE_NOT_FOUND`、统计为 0）。走后台网页发卡没有这个问题。
2. **Node 不在 SSH 默认 PATH**。镜像的 node 在 `/usr/local/lighthouse/softwares/nodejs/node/bin`，
   已软链到 `/usr/local/bin`。该目录对 `locator` 用户靠 ACL 授权
   （`setfacl -m u:locator:rx /usr/local/lighthouse{,/softwares,/softwares/nodejs}`），
   重装 Node 或改目录权限后要补一次，否则 `203/EXEC Permission denied`。
3. **自签证书只签了 IP**。换 IP（重装实例）就要重签证书并重出 APK。
4. **单进程 JSON 存储**。所有写入串行落盘，单机几十并发没问题；上量后再说。
5. **无自动备份**。手工 `cp -a /opt/locator-license/data /root/locator-data-bak`。

## 安全加固（2026-12-02 已完成）

| 项 | 处理 |
|---|---|
| SSH 密码登录 | **已关**。只允许密钥；root 走 `prohibit-password`；`MaxAuthTries 3`、`LoginGraceTime 20`、X11 关闭。配置 `/etc/ssh/sshd_config.d/00-hardening.conf`，**删掉即可恢复** |
| 验证码泄露 | **已修**：生产环境未配 SMTP 时 `/auth/send-code` 返回 503，不再下发 `devCode` |
| 限流被 XFF 绕过 | **已修**：`trust proxy` 由 `true` 改为 `loopback` |
| `/health` 信息泄露 | **已修**：只回 `ok/service/uptime`，经营数据走需登录的 `/v1/admin/stats` |
| CORS | **已删**：原生 App 与同源后台都不需要；要开用 `CORS_ORIGIN=https://xxx` |
| 安全响应头 | `nosniff` / `X-Frame-Options: DENY` / `Referrer-Policy` / 后台 CSP |
| 明文 HTTP | **已封**：Node 只听 127.0.0.1，公网只走 8443 TLS；App 侧 `cleartextTrafficPermitted=false` |
| 进程权限 | Node 以 `locator` 系统用户运行，`UMask=0077` |
| 数据文件 | `data/` 700，文件 600；`.env` 600 |
| 暴露端口 | 公网仅 22 / 8443（80 已收到本机 8080，8787 防火墙规则已删） |
| 依赖 | `npm audit` 0 漏洞 |

### 仍未做

1. **正式证书**：等域名备案，根治「换 IP 就要重打包」。
2. **主机安全未开启**：腾讯云「主机安全/云镜」在本机是 inactive，控制台开启后有暴破拦截与告警。
3. **无自动备份**：建议 cron 每日打包 data 目录。
4. **fail2ban**：OpenCloudOS 9 仓库无此包，靠 `MaxAuthTries 3` + IP 锁定兜底。

## 切换正式 HTTPS（备案下来后）

1. 域名解析到 <SERVER_IP>，备案通过。
2. `certbot --nginx` 或装腾讯云 SSL 证书，签发到域名。
3. 把 `locator.conf` 的 `listen 8443 ssl` 改成 `listen 443 ssl`，证书路径换掉。
4. App 侧：`local.properties` → `server.releaseUrl=https://license.xxx.com/v1`；
   删掉 `network_security_config.xml` 里的 `@raw/locator_ca` 与对应 pem 文件（App + admin 两处）。
5. 重出 App 与后台 APK。旧包写死 IP + 自签 CA，换 IP 或证书后即失效，需强制升级。
6. 防火墙删掉 8443，只留 443。
