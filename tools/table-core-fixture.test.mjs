import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { join } from 'node:path';
import { realTableCore, tableCoreIntegrity } from './real-table-core.mjs';

const walk = dir => readdirSync(dir, { withFileTypes: true }).flatMap(e => (e.isDirectory() ? walk(join(dir, e.name)) : [join(dir, e.name)]));

test('vendored table-core fixture matches the SRI hash pinned in the templates', () => {
  const hashes = new Set(walk('src/main/webapp').filter(f => f.endsWith('.html'))
    .flatMap(f => readFileSync(f, 'utf8').match(/<script\b[^>]*table-core@8\.21\.3[^>]*>/g) || [])
    .map(tag => tag.match(/integrity="([^"]+)"/)[1]));
  assert.deepEqual([...hashes], [tableCoreIntegrity()]);
});

test('real table-core gives columns a default cell that needs a cell context', () => {
  const core = realTableCore();
  const table = core.createTable({ columns: [{ accessorKey: 'a' }], data: [{ a: 1 }], state: {}, onStateChange() {}, getCoreRowModel: core.getCoreRowModel() });
  table.setOptions(o => ({ ...o, state: table.initialState }));
  const cell = table.getRowModel().rows[0].getVisibleCells()[0];
  assert.throws(() => cell.column.columnDef.cell(1), /renderValue is not a function/);
  assert.equal(cell.column.columnDef.cell(cell.getContext()), '1');
});
