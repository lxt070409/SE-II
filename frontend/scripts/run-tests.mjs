import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import esbuild from 'esbuild';

const frontendDir = resolve(fileURLToPath(new URL('..', import.meta.url)));
// 中间产物放项目内 node_modules/.cache：Windows 下杀软常拦截 esbuild 子进程写 %TEMP%（Access is denied）
const cacheRoot = join(frontendDir, 'node_modules', '.cache', 'xilitai-tests');
mkdirSync(cacheRoot, { recursive: true });
let tempDir = mkdtempSync(join(cacheRoot, 'run-'));
let bundlePath = join(tempDir, 'annotation-m1.regression.cjs');

function makeBundle() {
  // esbuild JS API：node_modules/.bin/esbuild 在 Windows 上是 sh 包装脚本，execFileSync 无法直接 spawn（ENOENT）
  esbuild.buildSync({
    entryPoints: [join(frontendDir, 'tests', 'annotation-m1.regression.ts')],
    bundle: true,
    platform: 'node',
    format: 'cjs',
    outfile: bundlePath,
    alias: { '@': join(frontendDir, 'src') },
    define: {
      'import.meta.env.DEV': 'true',
      'import.meta.env.VITE_API_BASE_URL': '"/api/v1"',
    },
  });
}

try {
  try {
    makeBundle();
  } catch (error) {
    // 个别环境仍禁止写项目内目录，退回系统临时目录
    if (!/Access is denied|EPERM|EACCES/.test(String(error && error.message))) throw error;
    rmSync(tempDir, { recursive: true, force: true });
    tempDir = mkdtempSync(join(tmpdir(), 'xilitai-fe-test-'));
    bundlePath = join(tempDir, 'annotation-m1.regression.cjs');
    makeBundle();
  }
  execFileSync(process.execPath, ['--test', bundlePath], {
    cwd: frontendDir,
    stdio: 'inherit',
  });
} finally {
  rmSync(tempDir, { recursive: true, force: true });
}
