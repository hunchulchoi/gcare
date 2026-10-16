/** Care-demand snapshot history: TanStack core table with server search/filter/sort and a read-only detail view. */
import { cellText } from './table-cell.js';
import { applyCodeLabels, codeLabel } from './code-labels.js';
import { createModalDialog } from './modal-dialog.js';
const genders = { M: '남아', F: '여아' };

export function yesNo(value) {
  return value === true ? '예' : value === false ? '아니요' : '-';
}
export function genderLabel(value) {
  if (value == null || value === '') return '-';
  return Object.prototype.hasOwnProperty.call(genders, value) ? genders[value] : String(value);
}
export function formatTime(value) {
  if (value == null || value === '') return '-';
  const date = new Date(Number(value));
  if (Number.isNaN(date.getTime())) return '-';
  const pad = number => String(number).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
function localDay(value, offset) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value || '');
  return match ? new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]) + offset).getTime() : null;
}
/** Builds query parameters; captured dates are local calendar days converted to an epoch range [from, to + 1 day). */
export function snapshotListParams(state) {
  const params = new URLSearchParams();
  const q = (state.q || '').trim();
  if (q) params.set('q', q);
  const from = localDay(state.capturedFrom, 0);
  const to = localDay(state.capturedTo, 1);
  if (from != null) params.set('capturedFrom', String(from));
  if (to != null) params.set('capturedTo', String(to));
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
export function snapshotDetailUrl(base, snapshotId) {
  return `${base}/${encodeURIComponent(snapshotId)}`;
}
export function snapshotErrorMessage(status) {
  if (status === 400) return '검색어(사본 번호)와 동결 기간 조건을 확인해 주세요.';
  if (status === 403) return '돌봄 수요 이용에 필요한 권한과 동의를 확인해 주세요.';
  if (status === 404) return '해당 사본을 찾을 수 없습니다.';
  return '사본 정보를 불러오지 못했습니다. 다시 조회해 주세요.';
}

const columns = [
  { accessorKey: 'snapshotNo', header: '사본 번호', meta: { format: value => `#${value}` } },
  { accessorKey: 'capturedAt', header: '동결 일시', meta: { format: formatTime } },
  { accessorKey: 'careType', header: '돌봄 유형', enableSorting: false, meta: { format: value => codeLabel('careType', value) } },
  { accessorKey: 'regionCode', header: '지역', enableSorting: false, meta: { format: value => codeLabel('region', value) } },
  { accessorKey: 'preferredPool', header: '희망 인력풀', enableSorting: false },
  { accessorKey: 'multiChildCare', header: '동시돌봄', enableSorting: false, meta: { format: yesNo } },
  { accessorKey: 'cctvPresent', header: 'CCTV', enableSorting: false, meta: { format: yesNo } },
  { accessorKey: 'childCount', header: '아이 수', enableSorting: false, meta: { format: value => `${value || 0}명` } },
  { id: 'detail', header: '상세', enableSorting: false },
];
const detailFields = {
  demandSnapshotId: value => value ?? '-', capturedAt: formatTime, careType: value => codeLabel('careType', value),
  regionCode: value => codeLabel('region', value), preferredPool: value => value ?? '-', contactableTime: value => value ?? '-',
  careStartAt: formatTime, careEndAt: formatTime, multiChildCare: yesNo, cctvPresent: yesNo,
  childCount: value => `${value || 0}명`, snapshotNo: value => (value == null ? '-' : `#${value}`),
};

export function registerDemandSnapshots(doc, dialog) {
  const root = doc.querySelector('[data-demand-snapshots]');
  if (!root) return () => {};
  applyCodeLabels(doc);
  const view = doc.defaultView || window;
  const status = root.querySelector('[data-table-status]');
  const retry = root.querySelector('[data-table-retry]');
  const core = view.TableCore;
  if (!core?.createTable || !core?.getCoreRowModel) {
    status.textContent = '조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    retry.disabled = false;
    const reload = () => view.location.reload();
    retry.addEventListener('click', reload);
    return () => retry.removeEventListener('click', reload);
  }
  const form = root.querySelector('[data-table-filters]');
  const element = root.querySelector('[data-snapshots-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const detail = root.querySelector('[data-snapshot-detail]');
  const detailBody = detail.querySelector('[data-snapshot-children]').querySelector('tbody');
  const detailHeading = detail.querySelector('[data-detail-heading]');
  // The dialog lives directly under body so the whole page can be made inert while it is open.
  doc.body?.append(detail);
  const shell = createModalDialog(doc, detail, { title: detailHeading, onEscape: () => closeDetail() });
  let filters = { q: '', capturedFrom: '', capturedTo: '' };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let detailSequence = 0;
  let controller;
  let detailController;
  let debounce;
  let detailOrigin = null;

  const table = core.createTable({
    columns, data: [], state: {}, rowCount: 0, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => String(row.demandSnapshotId),
    manualSorting: true, manualFiltering: true, manualPagination: true,
    enableMultiSort: false, enableSortingRemoval: false, autoResetPageIndex: false,
    onStateChange: updater => {
      const old = state;
      state = typeof updater === 'function' ? updater(state) : updater;
      if (old.sorting !== state.sorting || old.pagination.pageSize !== state.pagination.pageSize) {
        state = { ...state, pagination: { ...state.pagination, pageIndex: 0 } };
      }
      table.setOptions(options => ({ ...options, state }));
      load();
    },
  });
  let state = { ...table.initialState, sorting: [{ id: 'snapshotNo', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function render() {
    for (const header of element.querySelectorAll('th[data-sort-column]')) {
      const column = table.getColumn(header.dataset.sortColumn);
      const sorted = column.getIsSorted();
      header.setAttribute('aria-sort', sorted === 'asc' ? 'ascending' : sorted === 'desc' ? 'descending' : 'none');
      header.querySelector('button').textContent = column.columnDef.header + (sorted === 'asc' ? ' ↑' : sorted === 'desc' ? ' ↓' : '');
    }
    body.replaceChildren();
    const rows = table.getRowModel().rows;
    for (const row of rows) {
      const tr = doc.createElement('tr');
      for (const cell of row.getVisibleCells()) {
        const td = doc.createElement('td');
        if (cell.column.id === 'detail') {
          const button = doc.createElement('button');
          button.type = 'button';
          button.className = 'krds-btn small secondary';
          button.textContent = '사본 상세';
          button.dataset.snapshotRow = row.id;
          button.setAttribute('aria-label', `사본 #${row.original.snapshotNo} 상세 보기`);
          td.append(button);
        } else {
          const value = cell.getValue();
          td.textContent = cellText(cell);
        }
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : '조건에 맞는 작성완료(COMPLETE) 사본이 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    previous.disabled = loading || failed || !table.getCanPreviousPage();
    next.disabled = loading || failed || !table.getCanNextPage();
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요'
      : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
  }

  function invalidate() {
    sequence += 1;
    controller?.abort();
    loading = true;
    failed = false;
    table.setOptions(options => ({ ...options, data: [], rowCount: 0 }));
    status.textContent = '조회 중입니다.';
    render();
  }

  async function load() {
    if (!active) return;
    invalidate();
    const current = sequence;
    controller = new AbortController();
    const params = snapshotListParams({ ...filters, sorting: state.sorting, ...state.pagination });
    try {
      const response = await fetch(`${root.dataset.apiUrl}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== current) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        throw Object.assign(new Error('LOGIN'), { status: 401 });
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
      const result = await response.json();
      if (!active || sequence !== current) return;
      if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0
          || result.page !== state.pagination.pageIndex || result.size !== state.pagination.pageSize) {
        throw new Error('RESPONSE');
      }
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        table.setPageIndex(lastPage);
        return;
      }
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = `조회 결과 ${result.total.toLocaleString('ko-KR')}건입니다.`;
    } catch (error) {
      if (!active || sequence !== current || error.name === 'AbortError') return;
      failed = true;
      status.textContent = error.status === 401 ? '다시 로그인해 주세요.' : snapshotErrorMessage(error.status);
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
  }

  function validRange() {
    const to = form.elements.capturedTo;
    to.setCustomValidity(form.elements.capturedFrom.value && to.value && to.value < form.elements.capturedFrom.value
      ? '종료일은 시작일과 같거나 이후여야 합니다.' : '');
    return form.reportValidity();
  }
  function applyFilters() {
    clearTimeout(debounce);
    if (!validRange()) return;
    filters = { q: form.elements.q.value, capturedFrom: form.elements.capturedFrom.value, capturedTo: form.elements.capturedTo.value };
    table.setState(old => ({ ...old, pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }
  function submit(event) {
    event.preventDefault();
    applyFilters();
  }
  function input(event) {
    if (event.target.name !== 'q') return;
    clearTimeout(debounce);
    debounce = setTimeout(applyFilters, 300);
  }
  function change(event) {
    if (event.target.name !== 'q') applyFilters();
  }

  function closeDetail() {
    detailSequence += 1;
    detailController?.abort();
    if (shell.isOpen()) shell.hide();
    detailBody.replaceChildren();
    const row = detailOrigin;
    detailOrigin = null;
    const origin = row && [...body.querySelectorAll('button')].find(button => button.dataset.snapshotRow === row);
    if (origin?.isConnected) origin.focus();
  }
  function showDetail(snapshot) {
    for (const node of detail.querySelectorAll('[data-field]')) {
      const format = detailFields[node.dataset.field];
      node.textContent = format ? format(snapshot[node.dataset.field]) : '-';
    }
    detailBody.replaceChildren();
    const children = Array.isArray(snapshot.children) ? snapshot.children : [];
    children.forEach((child, index) => {
      const tr = doc.createElement('tr');
      for (const text of [String(index + 1), genderLabel(child.gender), child.relation ?? '-', child.birthYearMonth ?? '-']) {
        const td = doc.createElement('td');
        td.textContent = text;
        tr.append(td);
      }
      detailBody.append(tr);
    });
    if (!children.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = 4;
      td.textContent = '등록된 아이 정보가 없습니다.';
      tr.append(td);
      detailBody.append(tr);
    }
    if (!shell.isOpen()) shell.show();
  }
  async function openDetail(button) {
    if (button.disabled) return;
    detailSequence += 1;
    detailController?.abort();
    const current = detailSequence;
    detailController = new AbortController();
    detailOrigin = button.dataset.snapshotRow;
    button.disabled = true;
    button.setAttribute('aria-busy', 'true');
    button.textContent = '불러오는 중';
    status.textContent = '사본 상세를 불러오는 중입니다.';
    try {
      const response = await fetch(snapshotDetailUrl(root.dataset.apiUrl, button.dataset.snapshotRow), {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: detailController.signal,
      });
      if (!active || detailSequence !== current) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
      const snapshot = await response.json();
      if (!active || detailSequence !== current) return;
      if (!snapshot || typeof snapshot !== 'object' || String(snapshot.demandSnapshotId) !== button.dataset.snapshotRow) throw new Error('RESPONSE');
      status.textContent = `사본 #${snapshot.snapshotNo} 상세를 표시했습니다.`;
      showDetail(snapshot);
    } catch (error) {
      if (!active || detailSequence !== current || error.name === 'AbortError') return;
      const message = snapshotErrorMessage(error.status);
      status.textContent = message;
      try {
        await dialog.fire({ icon: 'error', title: '조회 실패', text: message, returnFocus: false });
      } catch {
        // The status region already carries the message when the dialog service is unavailable.
      }
      if (active && button.isConnected) button.focus();
    } finally {
      if (button.isConnected) {
        button.disabled = false;
        button.removeAttribute('aria-busy');
        button.textContent = '사본 상세';
      }
    }
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-detail-close]')) closeDetail();
    const row = event.target.closest('[data-snapshot-row]');
    if (row) openDetail(row);
  }

  const headerRow = doc.createElement('tr');
  for (const column of table.getAllLeafColumns()) {
    const th = doc.createElement('th');
    th.scope = 'col';
    if (column.getCanSort()) {
      th.dataset.sortColumn = column.id;
      const button = doc.createElement('button');
      button.type = 'button';
      button.className = 'table-sort';
      button.dataset.sort = column.id;
      button.textContent = column.columnDef.header;
      th.append(button);
    } else th.textContent = column.columnDef.header;
    headerRow.append(th);
  }
  element.querySelector('thead').replaceChildren(headerRow);
  form.addEventListener('submit', submit);
  form.addEventListener('input', input);
  form.addEventListener('change', change);
  root.addEventListener('click', click);
  detail.addEventListener('click', click);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  applyFilters();

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    detailSequence += 1;
    controller?.abort();
    detailController?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    detail.removeEventListener('click', click);
    shell.destroy();
    detail.remove();
    detailBody.replaceChildren();
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
