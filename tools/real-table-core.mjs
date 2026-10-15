import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import vm from 'node:vm';

/** Real @tanstack/table-core 8.21.3 UMD build (the pinned CDN artifact), kept only as a test fixture. See tools/fixtures/README.md. */
const file = new URL('./fixtures/table-core-8.21.3.umd.js', import.meta.url);

export const tableCoreIntegrity = () => 'sha384-' + createHash('sha384').update(readFileSync(file)).digest('base64');

export function realTableCore() {
  const sandbox = {};
  sandbox.globalThis = sandbox;
  vm.runInNewContext(readFileSync(file, 'utf8'), sandbox);
  return sandbox.TableCore;
}
