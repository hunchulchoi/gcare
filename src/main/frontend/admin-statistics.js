import { downloadResponse } from './file-transfer.js';
import { codeLabel, codeOptions } from './code-labels.js';
import { renderBarChart, splitZeroRows } from './svg-chart.js';
import { columnText } from './table-cell.js';

/**
 * Administrator operational statistics (ICARE-45), read only: stat cards from the summary API and TanStack core tables from the
 * distribution API. One filter form drives the cards, the tables and the CSV export, so all three show the same numbers. A change re-fetches
 * (text after a debounce); a newer load aborts the older one and stale responses are ignored. Null ratios are shown as "-".
 */
const DIMENSIONS = ['region', 'careType', 'timeBucket'];
const percent = value => (value === null ? '-' : `${(value * 100).toFixed(1)}%`);
const KEY_GROUP = { region: 'region', careType: 'careType' };
const count = value => `${Number(value).toLocaleString('ko-KR')}건`;
const money = value => `${Number(value).toLocaleString('ko-KR')}원`;
const CARDS = [
  ['demandCount', '수요 수', count], ['requestCount', '요청 수', count],
  ['approvedRequestCount', '승인 이상 요청', count], ['approvalRate', '승인율(승인 이상 요청/요청)', percent],
  ['confirmedDemandCount', '확정 수요', count], ['confirmationRate', '확정률(확정 수요/수요)', percent],
  ['autoCancelCount', '자동 취소', count],
  ['confirmedRequestCount', '확정 요청', count],
  ['activityReportRate', '실적 등록률(확정 요청 중)', percent], ['reviewRate', '후기 등록률(확정 요청 중)', percent],
  ['averageSatisfaction', '평균 만족도', value => (value === null ? '-' : `${value.toFixed(2)}점`)],
  ['voucherClaimCount', '바우처 청구(취소 제외)', count], ['voucherClaimAmount', '바우처 청구 금액', money], ['voucherPaidAmount', '바우처 지급 금액', money],
];
const KPIS = ['demandCount', 'requestCount', 'approvalRate', 'confirmationRate'];
const CHART_TITLES = { region: '지역별 분포', careType: '돌봄 유형별 분포', timeBucket: '돌봄 시작 시간대별 분포' };
const CHART_SERIES = [{ field: 'demandCount', name: '수요 수', className: 'chart-bar-a' }, { field: 'requestCount', name: '요청 수', className: 'chart-bar-b' }];
const isCount = value => Number.isSafeInteger(value) && value >= 0;
const isRatio = value => value === null || (typeof value === 'number' && value >= 0 && Number.isFinite(value));

export function registerAdminStatistics(doc, swal) {
  const root = doc.querySelector('[data-admin-statistics]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const core = view.TableCore;
  const filters = root.querySelector('[data-statistics-filters]');
  const notice = root.querySelector('[data-statistics-status]');
  const cards = root.querySelector('[data-statistics-cards]');
  const kpis = root.querySelector('[data-statistics-kpis]');
  const csv = root.querySelector('[data-statistics-csv]');
  const inputs = Array.from(filters.querySelectorAll('input,select,button'));
  const sections = DIMENSIONS.map(dimension => {
    const element = root.querySelector(`[data-statistics-table="${dimension}"]`);
    return { dimension, element, body: element.querySelector('tbody'), chart: root.querySelector(`[data-statistics-chart="${dimension}"]`), table: null };
  });
  if (!core?.createTable) {
    notice.textContent = '표 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    inputs.forEach(input => { input.disabled = true; });
    return () => {};
  }
  for (const section of sections) {
    section.table = core.createTable({
      columns: [
        { accessorKey: 'key', meta: { format: value => (value == null ? '(미지정)' : KEY_GROUP[section.dimension] ? codeLabel(KEY_GROUP[section.dimension], value) : value) } },
        { accessorKey: 'demandCount', meta: { format: count } }, { accessorKey: 'requestCount', meta: { format: count } },
      ], data: [], state: {},
      getCoreRowModel: core.getCoreRowModel(), manualSorting: true, manualFiltering: true, manualPagination: true,
      onStateChange() {}, renderFallbackValue: null,
    });
  }
  for (const [name, group] of [['regionCode', 'region'], ['careType', 'careType']]) {
    for (const { value, label } of codeOptions(group)) {
      const option = doc.createElement('option'); option.value = value; option.textContent = label; filters.elements[name].append(option);
    }
  }
  let active = true, locked = false, exporting = false, sequence = 0, controller, exportController, timer;
  const listeners = [];
  const on = (node, event, handler) => { node.addEventListener(event, handler); listeners.push(() => node.removeEventListener(event, handler)); };

  function params() {
    const query = new URLSearchParams();
    for (const name of ['from', 'to', 'regionCode', 'careType']) {
      const value = filters.elements[name].value.trim();
      if (value) query.set(name, value);
    }
    return query;
  }
  function validate() {
    const { from, to } = filters.elements;
    if (from.value && to.value && from.value > to.value) return '시작일이 종료일보다 늦습니다.';
    return '';
  }
  function setBusy(busy) {
    cards.setAttribute('aria-busy', String(busy)); kpis.setAttribute('aria-busy', String(busy));
    for (const section of sections) { section.element.setAttribute('aria-busy', String(busy)); section.chart.setAttribute('aria-busy', String(busy)); }
    if (csv) csv.disabled = locked || exporting || busy;
  }
  function clear() {
    cards.replaceChildren(); kpis.replaceChildren();
    for (const section of sections) { section.chart.replaceChildren(); section.table.setOptions(options => ({ ...options, data: [] })); section.body.replaceChildren(); }
  }
  function lock(status) {
    locked = true; controller?.abort(); exportController?.abort(); clearTimeout(timer); clear(); setBusy(false);
    inputs.forEach(input => { input.disabled = true; });
    notice.textContent = status === 401 ? '세션이 만료되었습니다. 다시 로그인해 주세요.' : '관리자 권한이 필요합니다.';
    if (status === 401) view.location.assign(root.dataset.loginUrl);
  }
  function renderCards(metrics) {
    cards.replaceChildren();
    for (const [field, label, format] of CARDS) {
      const li = doc.createElement('li'), name = doc.createElement('span'), value = doc.createElement('strong');
      name.textContent = label; value.textContent = format(metrics[field]);
      li.append(name, value); cards.append(li);
    }
  }
  function renderKpis(metrics) {
    kpis.replaceChildren();
    for (const field of KPIS) {
      const [, label, format] = CARDS.find(card => card[0] === field);
      const li = doc.createElement('li'), name = doc.createElement('span'), value = doc.createElement('strong');
      name.textContent = label; value.textContent = format(metrics[field]);
      li.append(name, value); kpis.append(li);
    }
  }
  function renderChart(section, items) {
    const label = item => (item.key == null ? '(미지정)' : KEY_GROUP[section.dimension] ? codeLabel(KEY_GROUP[section.dimension], item.key) : item.key);
    const { shown, omitted } = splitZeroRows(items, CHART_SERIES);
    const chart = renderBarChart(doc, { items: shown.map(item => ({ ...item, label: label(item) })), series: CHART_SERIES, format: count, title: CHART_TITLES[section.dimension] });
    section.chart.replaceChildren();
    if (items.length) {
      const legend = doc.createElement('ul');
      legend.setAttribute('class', 'chart-legend');
      for (const series of CHART_SERIES) { const li = doc.createElement('li'); li.textContent = series.name; legend.append(li); }
      section.chart.append(legend);
    }
    section.chart.append(chart);
    if (omitted) {
      const note = doc.createElement('p');
      note.setAttribute('class', 'chart-note');
      note.textContent = `0건 구간 ${omitted}개 생략 (전체 값은 아래 표에서 확인할 수 있습니다.)`;
      section.chart.append(note);
    }
  }
  const validSummary = data => data && data.metrics && CARDS.every(([field, , format]) => (format === count || format === money ? isCount(data.metrics[field]) : isRatio(data.metrics[field])));
  const validDistribution = (data, dimension) => data && data.dimension === dimension && Array.isArray(data.items)
    && data.items.every(item => (item.key === null || typeof item.key === 'string') && isCount(item.demandCount) && isCount(item.requestCount));
  function renderTable(section, items) {
    section.table.setOptions(options => ({ ...options, data: items }));
    section.body.replaceChildren();
    const rows = section.table.getRowModel().rows;
    if (!rows.length) {
      const tr = doc.createElement('tr'), td = doc.createElement('td');
      td.colSpan = 3; td.textContent = '조건에 맞는 데이터가 없습니다.'; tr.append(td); section.body.append(tr);
      return;
    }
    for (const row of rows) {
      const tr = doc.createElement('tr');
      for (const column of section.table.options.columns) {
        const td = doc.createElement('td'); td.textContent = columnText({ columnDef: column }, row.original[column.accessorKey]); tr.append(td);
      }
      section.body.append(tr);
    }
  }
  async function getJson(path, query, signal) {
    const response = await fetch(`${root.dataset.apiUrl}/${path}?${query}`, { credentials: 'same-origin', headers: { Accept: 'application/json' }, signal });
    if (response.status === 401 || response.status === 403) { const error = new Error('auth'); error.status = response.status; throw error; }
    if (!response.ok) { const error = new Error(response.status === 400 ? '조회 조건을 확인해 주세요.' : response.status === 413 ? '집계 대상이 너무 많습니다. 기간이나 조건을 좁혀 주세요.' : '통계를 불러오지 못했습니다. 잠시 후 다시 조회해 주세요.'); error.status = response.status; throw error; }
    return response.json();
  }
  async function load() {
    if (!active || locked) return;
    clearTimeout(timer);
    const current = ++sequence;
    controller?.abort(); controller = new AbortController();
    const invalid = validate();
    if (invalid) { clear(); setBusy(false); notice.textContent = invalid; return; }
    clear(); setBusy(true); notice.textContent = '통계를 불러오는 중입니다.';
    try {
      const query = params();
      const [summary, ...distributions] = await Promise.all([
        getJson('summary', query, controller.signal),
        ...DIMENSIONS.map(dimension => { const q = new URLSearchParams(query); q.set('dimension', dimension); return getJson('distribution', q, controller.signal); }),
      ]);
      if (!active || current !== sequence || locked) return;
      if (!validSummary(summary) || distributions.some((data, index) => !validDistribution(data, DIMENSIONS[index]))) throw new Error('통계 응답을 확인할 수 없습니다.');
      renderCards(summary.metrics); renderKpis(summary.metrics);
      sections.forEach((section, index) => { renderTable(section, distributions[index].items); renderChart(section, distributions[index].items); });
      notice.textContent = `수요 ${count(summary.metrics.demandCount)}, 요청 ${count(summary.metrics.requestCount)}을 집계했습니다.`;
    } catch (error) {
      if (!active || current !== sequence || error.name === 'AbortError') return;
      if (error.status === 401 || error.status === 403) { lock(error.status); return; }
      clear(); notice.textContent = error.message || '통계를 불러오지 못했습니다. 잠시 후 다시 조회해 주세요.';
    } finally {
      if (active && current === sequence && !locked) setBusy(false);
    }
  }
  async function exportCsv() {
    if (!active || locked || exporting) return;
    const invalid = validate();
    if (invalid) { notice.textContent = invalid; return; }
    exporting = true; setBusy(false);
    exportController = new AbortController();
    try {
      const response = await fetch(`${root.dataset.apiUrl}/export.csv?${params()}`, { headers: { Accept: 'text/csv' }, credentials: 'same-origin', cache: 'no-store', signal: exportController.signal });
      if (!active) return;
      if (response.status === 401 || response.status === 403) { lock(response.status); return; }
      if (!response.ok) { notice.textContent = response.status === 413 ? '집계 대상이 너무 많습니다. 기간이나 조건을 좁혀 주세요.' : '엑셀(CSV)을 내려받지 못했습니다. 잠시 후 다시 시도해 주세요.'; return; }
      await downloadResponse(doc, view, response, 'operational-statistics.csv');
      notice.textContent = '현재 조회 조건의 엑셀(CSV) 파일을 내려받았습니다.';
    } catch (error) {
      if (active && error.name !== 'AbortError') notice.textContent = '엑셀(CSV)을 내려받지 못했습니다. 잠시 후 다시 시도해 주세요.';
    } finally {
      exporting = false;
      if (active) { setBusy(false); notice.focus(); }
    }
  }

  on(filters, 'submit', event => { event.preventDefault(); load(); });
  for (const name of ['from', 'to']) on(filters.elements[name], 'change', load);
  for (const name of ['regionCode', 'careType']) on(filters.elements[name], 'change', load);
  if (csv) on(csv, 'click', exportCsv);
  load();
  return () => {
    active = false; locked = true; sequence++; clearTimeout(timer); controller?.abort(); exportController?.abort();
    listeners.forEach(remove => remove()); listeners.length = 0;
    clear(); notice.textContent = '';
  };
}
