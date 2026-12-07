/**
 * 命令行批量生成卡密（后台网页之外的备用通道）
 *
 * 用法：
 *   node scripts/gen-codes.js month 20
 *   node scripts/gen-codes.js            # 默认主力包 10 条
 *
 * 套餐来自 data/plans.json，与后台完全一致。
 */
import '../src/env.js';
import * as plans from '../src/plans.js';
import * as store from '../src/store.js';
import { buildRecords } from '../src/code-utils.js';

plans.init();
store.init();

const all = plans.all();
if (!all.length) {
  console.error('还没有任何套餐，请先启动服务进后台创建，或清空 data/plans.json 使用默认套餐');
  process.exit(1);
}

const planId = process.argv[2] || 'month';
const count = Math.min(Math.max(Number(process.argv[3] || 10), 1), 2000);

const plan = plans.get(planId);
if (!plan) {
  console.error(`未知套餐: ${planId}`);
  console.error(`可选: ${all.map((p) => `${p.id}(${p.name})`).join(' / ')}`);
  process.exit(1);
}

const now = new Date();
const p = (n) => String(n).padStart(2, '0');
const batchId = `${now.getFullYear()}${p(now.getMonth() + 1)}${p(now.getDate())}-${p(now.getHours())}${p(now.getMinutes())}-${plan.id}`;

const records = buildRecords(plan, count, { batchId, note: 'CLI 生成' });
const created = store.bulkCreate(records);

console.log(`套餐：${plan.name}（${plan.price} 元 / ${plan.total} 次 / ${plan.days} 天）`);
console.log(`新建 ${created} 条，重复跳过 ${count - created} 条`);
console.log(`批次：${batchId}`);
console.log('---- 卡密 ----');
records.forEach((r) => console.log(r.code));
console.log('\nCSV 可在后台「卡密管理 → 导出」按批次导出');
