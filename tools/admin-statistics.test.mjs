import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../src/main/frontend/admin-statistics.js', import.meta.url), 'utf8');
const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-statistics.html', import.meta.url), 'utf8');

test('one filter drives the summary, the three distributions and the CSV request', () => {
  assert.match(source, /getJson\('summary'/);
  assert.match(source, /getJson\('distribution'/);
  assert.match(source, /\/export\.csv\?\$\{params\(\)\}/);
  for (const dimension of ['region', 'careType', 'timeBucket']) assert.match(template, new RegExp(`data-statistics-table="${dimension}"`));
});

test('null ratios are shown as a dash, never as zero', () => {
  assert.match(source, /value === null \? '-'/);
});

test('newer loads abort older ones and the page only reads', () => {
  assert.match(source, /controller\?\.abort\(\)/);
  assert.match(source, /current !== sequence/);
  assert.doesNotMatch(source, /innerHTML|method:\s*'(POST|PUT|PATCH|DELETE)'/);
});

test('cards and tables render text and a missing key reads as unspecified', async () => {
  const { registerAdminStatistics } = await import('../src/main/frontend/admin-statistics.js');
  const nodes = new Map();
  const make = () => {
    const node = { dataset: {}, children: [], textContent: '', value: '', disabled: false, colSpan: 1, setAttribute() {}, addEventListener() {}, removeEventListener() {}, focus() {},
      append(...items) { node.children.push(...items); }, replaceChildren(...items) { node.children = items; },
      querySelectorAll: () => [] };
    const own = new Map();
    node.querySelector = selector => { if (!own.has(selector)) own.set(selector, make()); return own.get(selector); };
    return node;
  };
  const filters = make();
  filters.elements = { from: make(), to: make(), regionCode: make(), careType: make() };
  const root = make();
  root.dataset = { apiUrl: '/api/admin/statistics', loginUrl: '/login' };
  root.querySelector = selector => {
    if (selector === '[data-statistics-filters]') return filters;
    if (!nodes.has(selector)) nodes.set(selector, make());
    return nodes.get(selector);
  };
  const metrics = { demandCount: 4, requestCount: 6, approvedRequestCount: 3, approvalRate: 0.5, confirmedDemandCount: 1, confirmationRate: 0.25, autoCancelCount: 1, confirmedRequestCount: 1,
    activityReportCount: 1, activityReportRate: null, reviewCount: 1, reviewRate: 1, satisfactionScoredCount: 1, averageSatisfaction: null, voucherClaimCount: 1, voucherClaimAmount: 30000, voucherPaidAmount: 25000 };
  const core = { getCoreRowModel: () => () => ({}), createTable(options) {
    const table = { options, setOptions(update) { table.options = update(table.options); }, getRowModel: () => ({ rows: table.options.data.map(original => ({ original })) }) };
    return table;
  } };
  const view = { TableCore: core, location: { assign() {} } };
  const doc = { defaultView: view, createElement: () => make(), createElementNS: () => make(), querySelector: selector => (selector === '[data-admin-statistics]' ? root : null) };
  const old = globalThis.fetch;
  globalThis.fetch = async url => ({ ok: true, status: 200, json: async () => (String(url).includes('summary') ? { metrics }
    : { dimension: new URL(url, 'http://x').searchParams.get('dimension'), items: [{ key: null, demandCount: 1, requestCount: 2 }] }) });
  try {
    const release = registerAdminStatistics(doc, {});
    await new Promise(resolve => setTimeout(resolve, 20));
    const cards = nodes.get('[data-statistics-cards]').children.map(li => li.children.map(item => item.textContent));
    assert.deepEqual(cards.find(([label]) => label.startsWith('실적 등록률')), ['실적 등록률(확정 요청 중)', '-']);
    assert.deepEqual(cards.find(([label]) => label.startsWith('승인율')), ['승인율(승인 이상 요청/요청)', '50.0%']);
    const row = nodes.get('[data-statistics-table="region"]').querySelector('tbody').children[0];
    assert.deepEqual(row.children.map(td => td.textContent), ['(미지정)', '1건', '2건']);
    const kpis = nodes.get('[data-statistics-kpis]').children.map(li => li.children.map(item => item.textContent));
    assert.deepEqual(kpis.map(([label]) => label).length, 4);
    assert.deepEqual(kpis.find(([label]) => label.startsWith('확정률')), ['확정률(확정 수요/수요)', '25.0%']);
    const chart = nodes.get('[data-statistics-chart="region"]');
    assert.equal(chart.children.length, 2);
    release();
  } finally { globalThis.fetch = old; }
});

test('chart containers sit next to every distribution table and the tables stay', () => {
  for (const dimension of ['region', 'careType', 'timeBucket']) assert.match(template, new RegExp(`data-statistics-chart="${dimension}"`));
  assert.match(template, /data-statistics-kpis/);
  assert.match(source, /from '\.\/svg-chart\.js'/);
});

test('each distribution places its chart and table in one side-by-side group so the page stays short', () => {
  for (const dimension of ['region', 'careType', 'timeBucket']) {
    const group = template.match(new RegExp(`<div class="stat-distribution">\\s*<div class="chart-block" data-statistics-chart="${dimension}"[\\s\\S]*?data-statistics-table="${dimension}"[\\s\\S]*?</table>\\s*</div>\\s*</div>`));
    assert.ok(group, dimension);
  }
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8');
  assert.match(css, /\.stat-distribution\s*\{[^}]*grid-template-columns/);
});
