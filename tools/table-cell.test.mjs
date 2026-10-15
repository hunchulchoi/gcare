import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { cellText } from '../src/main/frontend/table-cell.js';
import { realTableCore } from './real-table-core.mjs';

const dir = new URL('../src/main/frontend/', import.meta.url);
const modules = readdirSync(dir).filter(f => f.endsWith('.js')).map(f => [f, readFileSync(new URL(f, dir), 'utf8')]);

test('no frontend module passes raw values to TanStack columnDef.cell or declares column cell renderers', () => {
  for (const [name, source] of modules) {
    assert.doesNotMatch(source, /columnDef\.cell\b/, `${name} must render via cellText(), not columnDef.cell`);
    assert.doesNotMatch(source, /accessorKey:[^}]*\bcell:/, `${name} must declare formats in meta.format`);
  }
});

test('cellText formats through meta.format and falls back to a dash, with the real table core', () => {
  const core = realTableCore();
  const table = core.createTable({
    columns: [{ accessorKey: 'n', meta: { format: v => `#${v}` } }, { accessorKey: 'plain' }, { accessorKey: 'empty' }],
    data: [{ n: 3, plain: 'x', empty: '' }], state: {}, onStateChange() {}, getCoreRowModel: core.getCoreRowModel(),
  });
  table.setOptions(o => ({ ...o, state: table.initialState }));
  const cells = table.getRowModel().rows[0].getVisibleCells();
  assert.equal(cells.map(cellText).join('|'), '#3|x|-');
});
