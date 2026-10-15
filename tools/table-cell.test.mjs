import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { cellText, shortId, compactTime, fileSize, setCell } from '../src/main/frontend/table-cell.js';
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

test('shortId shortens UUIDs, keeps other text and dashes empty values', () => {
  assert.equal(shortId('1bb270d3-aaaa-4bbb-8ccc-1234567890ab'), '1bb270d3');
  assert.equal(shortId('M-2026-0001'), 'M-2026-0001');
  assert.equal(shortId('CREDENTIAL:1bb270d3-aaaa-4bbb-8ccc-1234567890ab'), 'CREDENTIAL:1bb270d3');
  assert.equal(shortId(''), '-');
  assert.equal(shortId(null), '-');
});

test('compactTime renders Asia/Seoul YYYY-MM-DD HH:mm in 24h', () => {
  assert.equal(compactTime(Date.UTC(2026, 9, 15, 9, 9, 4)), '2026-10-15 18:09');
  assert.equal(compactTime('2026-10-15T15:30:00Z'), '2026-10-16 00:30');
  assert.equal(compactTime(null), '-');
  assert.equal(compactTime('nope'), '-');
});

test('fileSize is human readable', () => {
  assert.equal(fileSize(512), '512 B');
  assert.equal(fileSize(84 * 1024), '84 KB');
  assert.equal(fileSize(1.2 * 1024 * 1024), '1.2 MB');
  assert.equal(fileSize(null), '-');
});

test('setCell marks id cells with a title holding the full value', () => {
  const td = {};
  const id = '1bb270d3-aaaa-4bbb-8ccc-1234567890ab';
  setCell(td, 'id', id);
  assert.deepEqual([td.className, td.textContent, td.title], ['cell-id', '1bb270d3', id]);
});

test('listed table modules use the shared compact cell helpers', () => {
  const src = name => readFileSync(new URL(name, dir), 'utf8');
  for (const name of ['admin-activity-reviews.js', 'admin-voucher-claims.js', 'admin-notification-dispatches.js', 'match-requests.js', 'activity-reports.js', 'admin-review-expiries.js', 'admin-match-requests.js', 'credentials.js', 'profile-history.js']) {
    assert.match(src(name), /shortId|setCell|fillCell|fillColumnCell/, `${name} must shorten identifiers`);
  }
  for (const name of ['activity-reports.js', 'admin-review-expiries.js', 'admin-match-requests.js', 'credentials.js', 'profile-history.js', 'admin-consents.js', 'inspection-history.js', 'review-categories.js', 'satisfaction-reviews.js', 'voucher-claims.js', 'admin-member-directory.js', 'admin-voucher-eligible-users.js']) {
    assert.match(src(name), /compactTime|'time'/, `${name} must use compactTime for table timestamps`);
  }
  assert.match(src('credentials.js'), /fileSize/);
  assert.match(src('credentials.js'), /codeLabel\('documentType'/);
});
