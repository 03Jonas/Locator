/**
 * 邮件发送
 *
 * 只有「用户主动绑定邮箱」时才发信，量很小，用普通 SMTP 即可。
 *
 * 两种运行模式：
 *   1. 配了 SMTP_HOST → 真发邮件
 *   2. 没配           → 开发模式，验证码打到服务端日志，并在接口响应里
 *                       带 devCode（仅非 production 环境），方便真机联调
 *
 * .env 示例（QQ 邮箱 / 163 / 腾讯企业邮都适用）：
 *   SMTP_HOST=smtp.qq.com
 *   SMTP_PORT=465
 *   SMTP_USER=you@qq.com
 *   SMTP_PASS=授权码（不是登录密码）
 *   SMTP_FROM=Locator <you@qq.com>
 */
import nodemailer from 'nodemailer';

const HOST = (process.env.SMTP_HOST || '').trim();
const PORT = Number(process.env.SMTP_PORT || 465);
const USER = (process.env.SMTP_USER || '').trim();
const PASS = (process.env.SMTP_PASS || '').trim();
const FROM = (process.env.SMTP_FROM || USER || 'no-reply@locator.local').trim();

let transporter = null;

function transport() {
  if (!HOST) return null;
  if (!transporter) {
    transporter = nodemailer.createTransport({
      host: HOST,
      port: PORT,
      // 465 走隐式 TLS，587 走 STARTTLS（nodemailer 会自动升级）
      secure: PORT === 465,
      auth: USER ? { user: USER, pass: PASS } : undefined,
      connectionTimeout: 8000,
      greetingTimeout: 8000,
      socketTimeout: 12000
    });
  }
  return transporter;
}

/**
 * 是否允许把验证码直接回给请求方。
 *
 * 必须同时满足两条才开：非 production、显式设了 ALLOW_DEV_CODE=1。
 * 早期实现只看「没配 SMTP 且 NODE_ENV 不是 production」，结果线上漏配 NODE_ENV
 * 时等于对全网开放：任何人输入别人的邮箱就能拿到验证码，再走 /account/restore
 * 把对方的卡密额度搬到自己设备上。默认必须是关的。
 */
export function isDevMode() {
  return process.env.NODE_ENV !== 'production' && process.env.ALLOW_DEV_CODE === '1';
}

/**
 * 发验证码。
 * 发送失败抛出明确错误，让上层能清掉冷却、让用户立刻重试。
 */
export async function sendVerifyCode(email, code) {
  const t = transport();
  if (!t) {
    // 生产环境未配 SMTP：宁可报错，也不能把验证码吐出去
    if (!isDevMode()) {
      const e = new Error('邮箱验证暂未开通，请联系客服');
      e.status = 503;
      throw e;
    }
    console.log(`[mail] 开发模式（未配置 SMTP）→ ${email} 的验证码：${code}`);
    return { dev: true };
  }

  const minutes = Math.round(Number(process.env.CODE_TTL_SECONDS || 300) / 60);
  try {
    await t.sendMail({
      from: FROM,
      to: email,
      subject: `【Locator】验证码 ${code}`,
      text: `你的验证码是 ${code}，${minutes} 分钟内有效。\n如果不是你本人操作，忽略本邮件即可。`,
      html: `<div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;font-size:15px;line-height:1.7;color:#1c1c1e">
  <p>你的验证码是</p>
  <p style="font-size:30px;font-weight:700;letter-spacing:6px;margin:12px 0">${code}</p>
  <p style="color:#8a8a8e;font-size:13px">${minutes} 分钟内有效。如果不是你本人操作，忽略本邮件即可。</p>
</div>`
    });
    return { dev: false };
  } catch (e) {
    console.error('[mail] 发送失败', e.message);
    throw new Error('验证码发送失败，请稍后重试');
  }
}
