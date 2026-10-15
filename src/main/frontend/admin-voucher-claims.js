import { downloadResponse } from './file-transfer.js';

/** Administrator voucher claim view: TanStack core table with server filters, a detail panel, proof download and a CSV export of the same filters. */
const statusLabels = { SUBMITTED: '제출됨' };
const proofLabels = { CLEAN: '검사 완료', QUARANTINED: '검사 미완료(격리 중)', REJECTED: '악성파일 탐지로 차단' };

export function statusLabel(value) {
  return Object.prototype.hasOwnProperty.call(statusLabels, value) ? statusLabels[value] : String(value ?? '-');
}
export function proofLabel(proof) {
  return Object.prototype.hasOwnProperty.call(proofLabels, proof?.scanStatus) ? proofLabels[proof.scanStatus] : '확인 필요';
}
export function formatMoney(value) {
  return Number.isFinite(Number(value)) ? `${Number(value).toLocaleString('ko-KR')}원` : '-';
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
/** Filter parameters shared by the list and the export, so both always cover the same rows. Submitted dates are local days: [from, to + 1 day). */
export function claimExportParams(state) {
  const params = new URLSearchParams();
  for (const key of ['q', 'memberId', 'categoryCode', 'status']) {
    const value = (state[key] || '').trim();
    if (value) params.set(key, value);
  }
  const from = localDay(state.submittedFrom, 0);
  const to = localDay(state.submittedTo, 1);
  if (from != null) params.set('submittedFrom', String(from));
  if (to != null) params.set('submittedTo', String(to));
  return params;
}
export function claimListParams(state) {
  const params = claimExportParams(state);
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
export function errorMessage(status) {
  if (status === 400) return '검색어와 제출 기간 조건을 확인해 주세요.';
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '바우처 청구 내역을 불러오지 못했습니다. 다시 조회해 주세요.';
}
export function exportErrorMessage(status) {
  if (status === 413) return '내려받을 행이 너무 많습니다. 조회 조건을 좁혀 다시 시도해 주세요.';
  if (status === 400) return '조회 조건을 확인해 주세요.';
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '엑셀 파일을 내려받지 못했습니다. 잠시 후 다시 시도해 주세요.';
}

const columns = [
  { accessorKey: 'claimId', header: '청구 번호', enableSorting: false },
  { accessorKey: 'memberId', header: '청구자 식별값', enableSorting: false },
  { accessorKey: 'submittedAt', header: '제출 시각', cell: formatTime },
  { accessorKey: 'categoryCode', header: '지원 분류', enableSorting: false },
  { accessorKey: 'itemCount', header: '명세 건수' },
  { accessorKey: 'totalAmount', header: '청구 금액', cell: formatMoney },
  { accessorKey: 'status', header: '상태', enableSorting: false, cell: statusLabel },
];

export function registerAdminVoucherClaims(doc, swal) {
  const root = doc.querySelector('[data-admin-voucher-claims]');
  if (!root) return () => {};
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
  const element = root.querySelector('[data-claims-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const summaryLabel = root.querySelector('[data-table-summary]');
  const exportButton = root.querySelector('[data-export]');
  const panel = root.querySelector('[data-claim-detail]');
  const detailStatus = panel.querySelector('[data-detail-status]');
  let filters = { q: '', status: '', memberId: '', categoryCode: '', submittedFrom: '', submittedTo: '' };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let detailSequence = 0;
  let exporting = false;
  let controller;
  let detailController;
  let exportController;
  let debounce;
  let opener = null;

  const table = core.createTable({
    columns, data: [], state: {}, rowCount: 0, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => String(row.claimId),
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
  let state = { ...table.initialState, sorting: [{ id: 'submittedAt', desc: true }], pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function cell(text) {
    const td = doc.createElement('td');
    td.textContent = text == null || text === '' ? '-' : String(text);
    return td;
  }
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
      const open = doc.createElement('td');
      const button = doc.createElement('button');
      button.type = 'button';
      button.className = 'krds-btn small secondary';
      button.dataset.openDetail = row.original.claimId;
      button.textContent = '상세 보기';
      button.setAttribute('aria-label', `청구 ${row.original.claimId} 상세 보기`);
      open.append(button);
      tr.append(open);
      for (const c of row.getVisibleCells()) {
        const value = c.getValue();
        tr.append(cell(c.column.columnDef.cell ? c.column.columnDef.cell(value) : value));
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length + 1;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : '조건에 맞는 바우처 청구가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    exportButton.disabled = loading || exporting;
    previous.disabled = loading || failed || !table.getCanPreviousPage();
    next.disabled = loading || failed || !table.getCanNextPage();
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요' : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
  }

  async function load() {
    if (!active) return;
    sequence += 1;
    const current = sequence;
    controller?.abort();
    controller = new AbortController();
    loading = true;
    failed = false;
    table.setOptions(options => ({ ...options, data: [], rowCount: 0 }));
    status.textContent = '조회 중입니다.';
    render();
    const params = claimListParams({ ...filters, sorting: state.sorting, ...state.pagination });
    try {
      const response = await fetch(`${root.dataset.apiUrl}?${params}`, { headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal });
      if (!active || sequence !== current) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        throw Object.assign(new Error('LOGIN'), { status: 401 });
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
      const result = await response.json();
      if (!active || sequence !== current) return;
      if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0 || result.page !== state.pagination.pageIndex
          || result.size !== state.pagination.pageSize || !result.summary) throw new Error('RESPONSE');
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        table.setPageIndex(lastPage);
        return;
      }
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = `조회 결과 ${result.total.toLocaleString('ko-KR')}건입니다.`;
      summaryLabel.textContent = `조회 조건 합계: 청구 ${Number(result.summary.claimCount).toLocaleString('ko-KR')}건, 명세 ${Number(result.summary.itemCount).toLocaleString('ko-KR')}건, 금액 ${formatMoney(result.summary.amountSum)}. 엑셀(CSV)도 같은 조건과 합계를 따릅니다.`;
    } catch (error) {
      if (!active || sequence !== current || error.name === 'AbortError') return;
      failed = true;
      summaryLabel.textContent = '';
      status.textContent = error.status === 401 ? '다시 로그인해 주세요.' : errorMessage(error.status);
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
  }

  function fill(list, pairs) {
    list.replaceChildren();
    for (const [term, value] of pairs) {
      const dt = doc.createElement('dt');
      dt.textContent = term;
      const dd = doc.createElement('dd');
      dd.textContent = value == null || value === '' ? '-' : String(value);
      list.append(dt, dd);
    }
  }
  function closeDetail() {
    detailSequence += 1;
    detailController?.abort();
    panel.hidden = true;
    opener?.focus();
    opener = null;
  }
  async function fetchJson(url, signal) {
    const response = await fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal });
    if (response.status === 401) {
      view.location.assign(root.dataset.loginUrl);
      throw Object.assign(new Error('LOGIN'), { name: 'AbortError' });
    }
    return response;
  }
  async function openDetail(claimId, trigger) {
    detailSequence += 1;
    const current = detailSequence;
    detailController?.abort();
    detailController = new AbortController();
    opener = trigger;
    panel.hidden = false;
    detailStatus.textContent = '상세를 불러오는 중입니다.';
    for (const selector of ['[data-detail-header]', '[data-detail-account]', '[data-detail-proofs]', '[data-detail-notes]', '[data-detail-items] tbody']) panel.querySelector(selector).replaceChildren();
    panel.focus();
    try {
      const response = await fetchJson(`${root.dataset.apiUrl}/${encodeURIComponent(claimId)}`, detailController.signal);
      if (!active || current !== detailSequence) return;
      if (!response.ok) {
        detailStatus.textContent = response.status === 404 ? '청구를 찾을 수 없습니다.' : errorMessage(response.status);
        return;
      }
      const detail = await response.json();
      if (!active || current !== detailSequence) return;
      renderDetail(detail);
      detailStatus.textContent = '상세를 불러왔습니다. 계좌번호와 예금주는 마스킹된 값만 표시합니다.';
      await loadNotes(detail.workNotes, current);
    } catch (error) {
      if (active && current === detailSequence && error.name !== 'AbortError') detailStatus.textContent = '상세를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.';
    }
  }
  function renderDetail(detail) {
    fill(panel.querySelector('[data-detail-header]'), [['청구 번호', detail.claimId], ['청구자', detail.memberId], ['상태', statusLabel(detail.status)], ['제출 시각', formatTime(detail.submittedAt)],
      ['지원 분류', detail.categoryCode], ['지원 유효기간', `${detail.eligibleValidFrom || '-'} ~ ${detail.eligibleValidTo || '-'}`], ['대상자 확인일', detail.eligibleCheckedOn],
      ['명세 건수', detail.itemCount], ['청구 금액', formatMoney(detail.totalAmount)]]);
    const itemTable = panel.querySelector('[data-detail-items]');
    const head = doc.createElement('tr');
    for (const title of ['신청 식별자', '돌보미 식별자', '돌봄 시작', '돌봄 종료', '지원 분류', '금액 규칙 버전', '명세 금액']) {
      const th = doc.createElement('th');
      th.scope = 'col';
      th.textContent = title;
      head.append(th);
    }
    itemTable.querySelector('thead').replaceChildren(head);
    itemTable.querySelector('tbody').replaceChildren(...detail.items.map(item => {
      const tr = doc.createElement('tr');
      tr.append(cell(item.matchRequestId), cell(item.caregiverId), cell(formatTime(item.careStartAt)), cell(formatTime(item.careEndAt)), cell(item.categoryCode), cell(item.amountVersion), cell(formatMoney(item.lineAmount)));
      return tr;
    }));
    const account = detail.account;
    fill(panel.querySelector('[data-detail-account]'), account
      ? [['계좌 버전', account.versionNo], ['은행 코드', account.bankCode], ['계좌번호', account.maskedAccountNumber], ['예금주', account.maskedHolderName], ['동의 문안 버전', account.consentDocVersion]]
      : [['입금계좌', '스냅샷을 찾을 수 없습니다.']]);
    const proofs = panel.querySelector('[data-detail-proofs]');
    proofs.replaceChildren();
    for (const proof of account?.proofs ?? []) {
      const li = doc.createElement('li');
      li.append(doc.createTextNode(`계좌사본 ${proof.proofNo}: ${proofLabel(proof)} `));
      if (proof.downloadable) {
        const button = doc.createElement('button');
        button.type = 'button';
        button.className = 'krds-btn small secondary';
        button.dataset.proofUrl = proof.downloadUrl;
        button.textContent = '내려받기';
        li.append(button);
      }
      proofs.append(li);
    }
  }
  async function loadNotes(notes, current) {
    const list = panel.querySelector('[data-detail-notes]');
    const params = new URLSearchParams({ subjectType: notes.subjectType, subjectId: notes.subjectId, size: '100' });
    const response = await fetchJson(`${root.dataset.notesUrl}?${params}`, detailController.signal);
    if (!active || current !== detailSequence) return;
    const li = doc.createElement('li');
    if (!response.ok) {
      li.textContent = '업무 메모를 불러오지 못했습니다.';
      list.append(li);
      return;
    }
    const data = await response.json();
    if (!active || current !== detailSequence) return;
    if (!data.items?.length) {
      li.textContent = '업무 메모가 없습니다.';
      list.append(li);
      return;
    }
    for (const note of data.items) {
      const item = doc.createElement('li');
      item.textContent = `${formatTime(note.createdAt)} · ${note.authorRole}: ${note.body}`;
      item.style.whiteSpace = 'pre-wrap';
      list.append(item);
    }
  }
  async function downloadProof(url, button) {
    button.disabled = true;
    try {
      const response = await fetchJson(url, detailController.signal);
      if (!response.ok) {
        detailStatus.textContent = '계좌사본을 내려받지 못했습니다.';
        return;
      }
      await downloadResponse(doc, view, response, 'bank-book');
    } catch (error) {
      if (active && error.name !== 'AbortError') detailStatus.textContent = '계좌사본을 내려받지 못했습니다.';
    } finally {
      if (active) button.disabled = false;
    }
  }
  async function exportCsv() {
    if (!active || exporting) return;
    exporting = true;
    exportController?.abort();
    exportController = new AbortController();
    render();
    try {
      const params = claimExportParams(filters);
      const response = await fetch(`${root.dataset.apiUrl}/export.csv?${params}`, { headers: { Accept: 'text/csv' }, credentials: 'same-origin', cache: 'no-store', signal: exportController.signal });
      if (!active) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) {
        status.textContent = exportErrorMessage(response.status);
        return;
      }
      await downloadResponse(doc, view, response, 'voucher-claims.csv');
      status.textContent = '현재 조회 조건의 엑셀(CSV) 파일을 내려받았습니다.';
    } catch (error) {
      if (active && error.name !== 'AbortError') status.textContent = exportErrorMessage(0);
    } finally {
      exporting = false;
      if (active) {
        render();
        status.focus();
      }
    }
  }

  function applyFilters() {
    clearTimeout(debounce);
    if (!form.reportValidity()) return;
    const to = form.elements.submittedTo;
    to.setCustomValidity(form.elements.submittedFrom.value && to.value && to.value < form.elements.submittedFrom.value ? '종료일은 시작일과 같거나 이후여야 합니다.' : '');
    if (!form.reportValidity()) return;
    filters = Object.fromEntries(Object.keys(filters).map(key => [key, form.elements[key].value]));
    table.setState(old => ({ ...old, pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }
  function submit(event) {
    event.preventDefault();
    applyFilters();
  }
  function input(event) {
    if (event.target.type !== 'search') return;
    clearTimeout(debounce);
    debounce = setTimeout(applyFilters, 300);
  }
  function change(event) {
    if (event.target.type !== 'search') applyFilters();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-export]')) exportCsv();
    if (event.target.closest('[data-detail-close]')) closeDetail();
    const open = event.target.closest('[data-open-detail]');
    if (open) openDetail(open.dataset.openDetail, open);
    const proof = event.target.closest('[data-proof-url]');
    if (proof) downloadProof(proof.dataset.proofUrl, proof);
  }

  const headerRow = doc.createElement('tr');
  const detailHeader = doc.createElement('th');
  detailHeader.scope = 'col';
  detailHeader.textContent = '상세';
  headerRow.append(detailHeader);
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

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    detailSequence += 1;
    controller?.abort();
    detailController?.abort();
    exportController?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
