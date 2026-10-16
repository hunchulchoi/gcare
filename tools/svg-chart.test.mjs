import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { barChartModel, renderBarChart } from '../src/main/frontend/svg-chart.js';

const series = [{ field: 'demandCount', name: '수요 수', className: 'chart-bar-a' }, { field: 'requestCount', name: '요청 수', className: 'chart-bar-b' }];
const items = [{ label: '서울', demandCount: 10, requestCount: 20 }, { label: '부산', demandCount: 5, requestCount: 0 }];
const fmt = value => `${value}건`;

test('bar widths are proportional to the largest value and labelled', () => {
  const model = barChartModel({ items, series, format: fmt, title: '지역별 분포' });
  const [seoul, busan] = model.rows;
  assert.equal(seoul.bars[1].width, model.maxBarWidth);
  assert.equal(seoul.bars[0].width, model.maxBarWidth / 2);
  assert.equal(busan.bars[1].width, 0);
  assert.equal(busan.bars[0].valueLabel, '5건');
  assert.match(model.summary, /지역별 분포/);
  assert.match(model.summary, /서울/);
  assert.match(model.summary, /수요 수 10건/);
});

test('empty data gives no rows and an all-zero maximum never divides by zero', () => {
  assert.equal(barChartModel({ items: [], series, format: fmt, title: 't' }).rows.length, 0);
  const zero = barChartModel({ items: [{ label: 'a', demandCount: 0, requestCount: 0 }], series, format: fmt, title: 't' });
  assert.ok(zero.rows[0].bars.every(bar => bar.width === 0 && Number.isFinite(bar.width)));
});

function fakeDoc() {
  const make = tag => ({ tag, attrs: {}, children: [], textContent: '', setAttribute(k, v) { this.attrs[k] = v; }, append(...c) { this.children.push(...c); } });
  return { createElementNS: (ns, tag) => make(tag), createElement: make };
}

test('rendered svg has role img, a title and class based colors; empty data renders an empty state', () => {
  const svg = renderBarChart(fakeDoc(), { items, series, format: fmt, title: '지역별 분포' });
  assert.equal(svg.attrs.role, 'img');
  assert.match(svg.attrs['aria-label'], /서울/);
  assert.equal(svg.children[0].tag, 'title');
  assert.ok(!JSON.stringify(svg).includes('"style"'));
  const empty = renderBarChart(fakeDoc(), { items: [], series, format: fmt, title: '지역별 분포' });
  assert.equal(empty.tag, 'p');
  assert.match(empty.textContent, /표시할 데이터가 없습니다/);
});

test('module has no hex colors, inline style or innerHTML', () => {
  const source = readFileSync(new URL('../src/main/frontend/svg-chart.js', import.meta.url), 'utf8');
  assert.doesNotMatch(source, /#[0-9a-fA-F]{3,6}\b|innerHTML|\.style\b|'style'/);
});

test('rows where every series is zero are split off so the chart stays compact (ICARE-65)', async () => {
  const { splitZeroRows } = await import('../src/main/frontend/svg-chart.js');
  const rows = [{ label: 'a', demandCount: 0, requestCount: 0 }, { label: 'b', demandCount: 0, requestCount: 3 }, { label: 'c', demandCount: 0, requestCount: 0 }];
  const { shown, omitted } = splitZeroRows(rows, series);
  assert.deepEqual(shown.map(row => row.label), ['b']);
  assert.equal(omitted, 2);
});

test('statistics charts omit zero buckets and say how many were left out', () => {
  const source = readFileSync(new URL('../src/main/frontend/admin-statistics.js', import.meta.url), 'utf8');
  assert.match(source, /splitZeroRows/);
  assert.match(source, /0건 구간 \$\{omitted\}개 생략/);
});
