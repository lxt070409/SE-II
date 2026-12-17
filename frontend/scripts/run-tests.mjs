import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { basename, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import esbuild from 'esbuild';

const PERMISSION_CODES = new Set(['EACCES', 'EPERM', 'EROFS']);

export function isPermissionError(error) {
  if (!error || typeof error !== 'object') return false;
  if (typeof error.code === 'string' && PERMISSION_CODES.has(error.code)) return true;
  return /Access is denied|EPERM|EACCES|EROFS/i.test(String(error.message ?? ''));
}

export function safeRemoveDir(dir, removeFn = rmSync) {
  if (!dir) return;
  try {
    removeFn(dir, { recursive: true, force: true });
  } catch {
    // 清理失败不应掩盖主错误或阻止权限回退
  }
}

/**
 * 优先在 primaryRoot（node_modules/.cache）创建临时目录并打包全部套件；
 * 目录创建（mkdirSync/mkdtempSync）或打包遇权限错误时回退到 fallbackRoot（系统 tmpdir）。
 */
export function prepareBundlesWithFallback({
  primaryRoot,
  fallbackRoot,
  buildIntoDir,
  mkdir = mkdirSync,
  mkdtemp = mkdtempSync,
  rm = rmSync,
}) {
  const attempt = (root, prefix) => {
    mkdir(root, { recursive: true });
    const dir = mkdtemp(join(root, prefix));
    try {
      const bundles = buildIntoDir(dir);
      return { dir, bundles };
    } catch (error) {
      safeRemoveDir(dir, rm);
      throw error;
    }
  };

  try {
    return attempt(primaryRoot, 'run-');
  } catch (error) {
    if (!isPermissionError(error)) throw error;
    return attempt(fallbackRoot, 'xilitai-fe-test-');
  }
}

function runMain() {
  const frontendDir = resolve(fileURLToPath(new URL('..', import.meta.url)));
  const testsDir = join(frontendDir, 'tests');
  const testFiles = readdirSync(testsDir)
    .filter((name) => name.endsWith('.regression.ts'))
    .sort();

  if (testFiles.length === 0) {
    throw new Error(`未在 ${testsDir} 下找到 *.regression.ts 测试文件`);
  }

  // 中间产物放项目内 node_modules/.cache：Windows 下杀软常拦截 esbuild 子进程写 %TEMP%（Access is denied）
  const cacheRoot = join(frontendDir, 'node_modules', '.cache', 'xilitai-tests');

  const buildAll = (targetDir) =>
    // esbuild JS API：node_modules/.bin/esbuild 在 Windows 上是 sh 包装脚本，execFileSync 无法直接 spawn（ENOENT）
    testFiles.map((file) => {
      const out = join(targetDir, `${basename(file, '.ts')}.cjs`);
      esbuild.buildSync({
        entryPoints: [join(testsDir, file)],
        bundle: true,
        platform: 'node',
        format: 'cjs',
        outfile: out,
        alias: { '@': join(frontendDir, 'src') },
        define: {
          'import.meta.env.DEV': 'true',
          'import.meta.env.VITE_API_BASE_URL': '"/api/v1"',
        },
      });
      return out;
    });

  let tempDir = null;
  try {
    const result = prepareBundlesWithFallback({
      primaryRoot: cacheRoot,
      fallbackRoot: tmpdir(),
      buildIntoDir: buildAll,
    });
    tempDir = result.dir;
    execFileSync(process.execPath, ['--test', ...result.bundles], {
      cwd: frontendDir,
      stdio: 'inherit',
    });
  } finally {
    safeRemoveDir(tempDir);
  }
}

if (process.argv[1] && import.meta.url === pathToFileURL(resolve(process.argv[1])).href) {
  runMain();
}
