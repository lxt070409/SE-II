import { execFileSync } from 'node:child_process';
import { mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const frontendDir = resolve(fileURLToPath(new URL('..', import.meta.url)));
const esbuildBin = join(frontendDir, 'node_modules', '.bin', 'esbuild');
const tempDir = mkdtempSync(join(tmpdir(), 'xilitai-fe-test-'));
const bundlePath = join(tempDir, 'annotation-m1.regression.cjs');

try {
  execFileSync(
    esbuildBin,
    [
      join(frontendDir, 'tests', 'annotation-m1.regression.ts'),
      '--bundle',
      '--platform=node',
      '--format=cjs',
      `--alias:@=${join(frontendDir, 'src')}`,
      '--define:import.meta.env.DEV=true',
      '--define:import.meta.env.VITE_API_BASE_URL="/api/v1"',
      `--outfile=${bundlePath}`,
    ],
    { cwd: frontendDir, stdio: 'inherit' },
  );
  execFileSync(process.execPath, ['--test', bundlePath], {
    cwd: frontendDir,
    stdio: 'inherit',
  });
} finally {
  rmSync(tempDir, { recursive: true, force: true });
}
