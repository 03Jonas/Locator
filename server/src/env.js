/**
 * 必须在其他模块之前被 import：ES 模块的顶层代码在导入时即执行，
 * 如果 .env 在读配置之后才加载，ADMIN_PASSWORD / DATA_DIR 会拿不到。
 */
import fs from 'node:fs';

try {
  if (fs.existsSync('.env')) process.loadEnvFile('.env');
} catch {
  /* Node 21.7 以下或文件格式异常，忽略 */
}
