import { setCell } from './table-cell.js';
const stateLabels = { AGREED: '동의', DISAGREED: '미동의', WITHDRAWN: '철회' };

export function registerAdminConsents(doc) {
  const root = doc.querySelector('[data-admin-consents]');
  if (!root) return () => {};
  const status = root.querySelector('[data-table-status]');
  const retry = root.querySelector('[data-table-retry]');
  const core = window.TableCore;
  if (!core?.createTable || !core?.getCoreRowModel) {
    status.textContent = '조회 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    retry.disabled = false;
    const reload = () => window.location.reload();
    retry.addEventListener('click', reload);
    return () => retry.removeEventListener('click', reload);
  }
  const form = root.querySelector('[data-table-filters]');
  const element = root.querySelector('[data-consent-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const columns = [
    { accessorKey: 'memberId', header: '회원 식별값' },
    { accessorKey: 'itemCode', header: '항목 코드' },
    { accessorKey: 'documentVersion', header: '문안 버전' },
    { accessorKey: 'state', header: '상태' },
    { accessorKey: 'changedAt', header: '변경 시각' },
    { accessorKey: 'revision', header: '변경 순서' },
    { id: 'history', header: '항목 이력', enableSorting: false },
  ];
  const table = core.createTable({
    columns, data: [], state: {}, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => row.historyId || JSON.stringify([row.memberId, row.itemCode]),
    manualSorting: true, manualFiltering: true, manualPagination: true,
    enableMultiSort: false, enableSortingRemoval: false, autoResetPageIndex: false,
  });
  let state = { ...table.initialState, sorting: [{ id: 'changedAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) },
    globalFilter: '', columnFilters: [] };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let controller;
  let debounce;

  table.setOptions(options => ({ ...options, state, rowCount: 0, onStateChange: updater => {
    const old = state;
    state = typeof updater === 'function' ? updater(state) : updater;
    const pendingSearch = form.elements.q.value !== state.globalFilter;
    clearTimeout(debounce);
    state = { ...state, globalFilter: form.elements.q.value };
    if (pendingSearch || old.sorting !== state.sorting || old.pagination.pageSize !== state.pagination.pageSize) {
      state = { ...state, pagination: { ...state.pagination, pageIndex: 0 } };
    }
    table.setOptions(current => ({ ...current, state }));
    load();
  } }));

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
        const value = cell.getValue();
        if (cell.column.id === 'history') {
          if (form.elements.mode.value === 'current') {
            const button = doc.createElement('button');
            button.type = 'button';
            button.className = 'krds-btn small tertiary';
            button.textContent = '이력 조회';
            button.dataset.historyRow = row.id;
            button.setAttribute('aria-label', `${row.original.memberId} · ${row.original.itemCode} 이력 조회`);
            td.append(button);
          } else td.textContent = '변경 이력';
        } else if (cell.column.id === 'state') td.textContent = stateLabels[value] || '확인 필요';
        else if (cell.column.id === 'changedAt') setCell(td, 'time', value);
        else if (cell.column.id === 'memberId') setCell(td, 'id', value);
        else td.textContent = value == null ? '-' : String(value);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다.' : '조회 조건에 맞는 결과가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    element.querySelector('caption').textContent = form.elements.mode.value === 'history' ? '회원별 동의 변경 이력' : '회원별 현재 동의 상태';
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
    const currentSequence = sequence;
    controller = new AbortController();
    const params = new URLSearchParams({ q: state.globalFilter || '', page: String(state.pagination.pageIndex),
      size: String(state.pagination.pageSize), sort: `${state.sorting[0].id},${state.sorting[0].desc ? 'desc' : 'asc'}` });
    for (const filter of state.columnFilters) if (filter.value) params.set(filter.id, filter.value);
    const endpoint = form.elements.mode.value === 'history' ? root.dataset.historyUrl : root.dataset.currentUrl;
    try {
      const response = await fetch(`${endpoint}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== currentSequence) return;
      if (response.status === 401) {
        window.location.assign(root.dataset.loginUrl);
        throw new Error('LOGIN');
      }
      if (!response.ok) throw new Error(response.status === 400 ? 'INPUT' : response.status === 403 ? 'ACCESS' : 'STORAGE');
      const result = await response.json();
      if (!active || sequence !== currentSequence) return;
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
      if (!active || sequence !== currentSequence || error.name === 'AbortError') return;
      failed = true;
      status.textContent = error.message === 'INPUT' ? '검색어·회원 식별값·항목 코드와 조회 조건을 확인해 주세요.'
        : error.message === 'ACCESS' ? '조회 권한을 확인해 주세요.'
        : error.message === 'LOGIN' ? '다시 로그인해 주세요.' : '목록을 불러오지 못했습니다. 다시 조회해 주세요.';
    } finally {
      if (active && sequence === currentSequence) {
        loading = false;
        render();
      }
    }
  }

  function applyFilters() {
    clearTimeout(debounce);
    table.setState(old => ({ ...old, globalFilter: form.elements.q.value,
      columnFilters: ['memberId', 'itemCode', 'state'].map(id => ({ id, value: form.elements[id].value })),
      pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }
  function submit(event) {
    event.preventDefault();
    if (form.reportValidity()) applyFilters();
  }
  function input(event) {
    if (event.target.name === 'q') {
      clearTimeout(debounce);
      invalidate();
      debounce = setTimeout(applyFilters, 300);
    } else if (event.target.name === 'memberId' || event.target.name === 'itemCode') {
      applyFilters();
    }
  }
  function change(event) {
    if (event.target.matches('select')) applyFilters();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    const history = event.target.closest('[data-history-row]');
    if (history) {
      const row = table.getRow(history.dataset.historyRow).original;
      form.elements.mode.value = 'history';
      form.elements.q.value = '';
      form.elements.state.value = '';
      form.elements.memberId.value = row.memberId;
      form.elements.itemCode.value = row.itemCode;
      applyFilters();
      status.tabIndex = -1;
      status.focus();
    }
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
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  applyFilters();
  function cleanup() {
    active = false;
    sequence += 1;
    controller?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    window.removeEventListener('pagehide', cleanup);
    doc.removeEventListener('htmx:beforeCleanupElement', beforeCleanup);
    table.setOptions(options => ({ ...options, data: [] }));
  }
  function beforeCleanup(event) {
    if (event.detail?.elt === root || event.detail?.elt?.contains(root)) cleanup();
  }
  window.addEventListener('pagehide', cleanup);
  doc.addEventListener('htmx:beforeCleanupElement', beforeCleanup);
  return cleanup;
}
