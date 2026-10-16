/** USER favorite caregivers: TanStack core table with server search/filter/sort, removal with a SweetAlert2 confirmation and a public profile detail. */
import { formatTime } from './admin-activity-reviews.js';
import { satisfactionText } from './caregiver-search.js';
import { createModalDialog } from './modal-dialog.js';

const debounced = new Set(['q']);
export const fieldLabels = {
  gender: '성별', birthYearMonth: '생년월', qualifications: '자격', experiences: '경력', availableAgeBands: '돌봄 가능 연령대',
  careTypes: '돌봄 유형', regionCodes: '활동 지역', activityTime: '활동 가능 시간', desiredHourlyRate: '희망 시급',
  emergencyCareAvailable: '긴급 돌봄 가능', selfIntroduction: '자기소개',
};
const writeMessages = {
  FAVORITE_LIMIT_REACHED: '관심 돌보미는 최대 100명까지 저장할 수 있습니다. 목록에서 일부를 해제한 뒤 다시 시도해 주세요.',
  FAVORITE_CAREGIVER_NOT_FOUND: '현재 승인되어 공개된 돌보미가 아니어서 관심 돌보미로 저장할 수 없습니다. 목록을 다시 조회해 주세요.',
};

export function statusText(status) {
  return status === 'AVAILABLE' ? '현재 승인됨' : '현재 이용 불가 (승인 종료 또는 비공개)';
}
function valueText(key, value) {
  if (value == null || value === '' || (Array.isArray(value) && !value.length)) return '-';
  if (Array.isArray(value)) return value.map(String).join(', ');
  if (key === 'desiredHourlyRate' && typeof value === 'number') return `${value.toLocaleString('ko-KR')}원`;
  if (typeof value === 'boolean') return value ? '가능' : '불가';
  return String(value);
}
export function summaryText(row) {
  if (row.status !== 'AVAILABLE') return '-';
  const fields = row.fields || {};
  const parts = [];
  if (fields.regionCodes?.length) parts.push(`지역 ${valueText('regionCodes', fields.regionCodes)}`);
  if (fields.careTypes?.length) parts.push(`유형 ${valueText('careTypes', fields.careTypes)}`);
  if (fields.desiredHourlyRate != null) parts.push(`시급 ${valueText('desiredHourlyRate', fields.desiredHourlyRate)}`);
  return parts.length ? parts.join(' · ') : '공개된 항목 없음';
}
/** Satisfaction summary column; unavailable caregivers show no profile data. */
export function satisfactionColumnText(row) {
  return row.status === 'AVAILABLE' ? satisfactionText(row.satisfaction) : '-';
}
export function errorMessage(status) {
  if (status === 403) return '이용자 권한과 필수 동의를 확인해 주세요.';
  if (status === 400) return '조회 조건을 확인해 주세요.';
  return '관심 돌보미를 불러오지 못했습니다. 다시 조회해 주세요.';
}
export function writeErrorMessage(status, code) {
  if (Object.prototype.hasOwnProperty.call(writeMessages, code)) return writeMessages[code];
  if (status === 403) return '이용자 권한과 필수 동의를 확인해 주세요.';
  return '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}
export function favoriteParams(state) {
  const params = new URLSearchParams();
  const q = (state.q || '').trim();
  if (q) params.set('q', q);
  if (state.status) params.set('status', state.status);
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
/** Idempotent add (PUT) or remove (DELETE) of one favorite. Throws an Error with status and code on a non-success response. */
export async function setFavorite(doc, url, id, on, signal, fetcher = fetch) {
  const token = doc.querySelector('meta[name="csrf-token"]')?.content;
  const header = doc.querySelector('meta[name="csrf-header"]')?.content;
  if (!token || !header) throw Object.assign(new Error('CSRF'), { status: 0 });
  const response = await fetcher(`${url}/${encodeURIComponent(id)}`, {
    method: on ? 'PUT' : 'DELETE', credentials: 'same-origin', signal, headers: { Accept: 'application/json', [header]: token },
  });
  if (!response.ok) {
    const problem = await response.json().catch(() => ({}));
    throw Object.assign(new Error('HTTP'), { status: response.status, code: problem.code });
  }
  return response;
}

const columns = [
  { id: 'caregiverId', header: '돌보미', accessorFn: row => row.displayLabel || '돌보미' },
  { id: 'status', header: '현재 상태', enableSorting: false, accessorFn: row => statusText(row.status) },
  { id: 'summary', header: '공개 요약', enableSorting: false, accessorFn: row => summaryText(row) },
  { id: 'satisfaction', header: '평균 만족도', enableSorting: false, accessorFn: row => satisfactionColumnText(row) },
  { id: 'approval', header: '승인 유효기간', enableSorting: false,
    accessorFn: row => (row.status !== 'AVAILABLE' ? '-' : row.approval?.validUntil ? `${row.approval.validUntil}까지 유효` : '승인됨 (종료일 없음)') },
  { id: 'createdAt', header: '저장 시각', accessorFn: row => formatTime(row.createdAt) },
  { id: 'actions', header: '관리', enableSorting: false, accessorFn: () => '' },
];

export function registerFavoriteCaregivers(doc, dialog) {
  const root = doc.querySelector('[data-favorite-caregivers]');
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
  const element = root.querySelector('[data-favorite-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const feedback = root.querySelector('[data-feedback]');
  const detail = root.querySelector('[data-detail]');
  const detailTitle = root.querySelector('[data-detail-title]');
  const detailStatus = root.querySelector('[data-detail-status]');
  const detailList = root.querySelector('[data-detail-list]');
  // The dialog lives directly under body so the whole page can be made inert while it is open.
  doc.body?.append(detail);
  let filters = readFilters();
  let loading = false;
  let failed = false;
  let active = true;
  let busy = false;
  let sequence = 0;
  let controller;
  let detailController;
  let writeController;
  let debounce;
  let detailLoading = null;
  let returnId = null;
  const shell = createModalDialog(doc, detail, { title: detailTitle, onEscape: () => closeDetail() });

  const table = core.createTable({
    columns, data: [], state: {}, rowCount: 0, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => String(row.caregiverId),
    manualSorting: true, manualFiltering: true, manualPagination: true, sortDescFirst: false,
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
  let state = { ...table.initialState, sorting: [{ id: 'createdAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function readFilters() {
    return { q: form.elements.q.value, status: form.elements.status.value };
  }
  function say(message) {
    feedback.textContent = message;
    feedback.focus();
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
      for (const cell of row.getVisibleCells()) {
        const td = doc.createElement('td');
        if (cell.column.id === 'actions') {
          const actions = [['remove', '관심 해제', 'secondary']];
          if (row.original.status === 'AVAILABLE') actions.unshift(['detail', '상세', 'tertiary']);
          for (const [action, label, kind] of actions) {
            const button = doc.createElement('button');
            button.type = 'button';
            button.className = `krds-btn small ${kind}`;
            button.dataset.action = action;
            button.dataset.id = row.original.caregiverId;
            button.textContent = label;
            button.setAttribute('aria-label', `${row.original.displayLabel || '돌보미'} ${label}`);
            button.disabled = busy;
            if (action === 'detail') {
              const on = detailLoading === row.original.caregiverId;
              button.setAttribute('aria-busy', String(on));
              if (on) button.textContent = '불러오는 중';
            }
            td.append(button);
          }
        } else td.textContent = cell.getValue() || '-';
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.'
        : '저장한 관심 돌보미가 없습니다. 돌보미 찾기에서 관심 돌보미를 저장해 보세요.';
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
    if (!active) return false;
    invalidate();
    const current = sequence;
    controller = new AbortController();
    const params = favoriteParams({ ...filters, sorting: state.sorting, ...state.pagination });
    try {
      const response = await fetch(`${root.dataset.apiUrl}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== current) return false;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        throw Object.assign(new Error('LOGIN'), { status: 401 });
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
      const result = await response.json();
      if (!active || sequence !== current) return false;
      if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0
          || result.page !== state.pagination.pageIndex || result.size !== state.pagination.pageSize
          || result.items.some(item => !item || typeof item.caregiverId !== 'string' || typeof item.status !== 'string')) {
        throw new Error('RESPONSE');
      }
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        table.setPageIndex(lastPage);
        return false;
      }
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = result.total ? `관심 돌보미 ${result.total.toLocaleString('ko-KR')}명입니다. (최대 ${result.limit}명)` : '저장한 관심 돌보미가 없습니다.';
      return true;
    } catch (error) {
      if (!active || sequence !== current || error.name === 'AbortError') return false;
      failed = true;
      status.textContent = error.status === 401 ? '다시 로그인해 주세요.' : errorMessage(error.status);
      return false;
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
  }
  function applyFilters() {
    clearTimeout(debounce);
    filters = readFilters();
    table.setState(old => ({ ...old, pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }

  function rowLabel(id) {
    return table.getRowModel().rows.find(row => row.original.caregiverId === id)?.original.displayLabel || '돌보미';
  }
  function detailButton(id) {
    return [...body.querySelectorAll('button')].find(button => button.dataset.action === 'detail' && button.dataset.id === id);
  }
  /** Only the clicked 상세 button shows the loading state; the other rows stay usable. */
  function markDetailBusy() {
    for (const button of body.querySelectorAll('button')) {
      if (button.dataset.action !== 'detail') continue;
      const on = detailLoading !== null && button.dataset.id === detailLoading;
      button.setAttribute('aria-busy', String(on));
      button.textContent = on ? '불러오는 중' : '상세';
    }
  }
  async function showDetail(id) {
    detailController?.abort();
    detailController = new AbortController();
    const current = detailController;
    detailLoading = id;
    returnId = id;
    markDetailBusy();
    try {
      const response = await fetch(`${root.dataset.profileUrl}/${encodeURIComponent(id)}/public-profile`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: current.signal,
      });
      if (!active || current.signal.aborted) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) throw new Error(response.status === 404 ? '현재 승인되어 공개된 프로필이 아닙니다. 목록을 다시 조회해 주세요.' : '상세 정보를 불러오지 못했습니다. 다시 시도해 주세요.');
      const profile = await response.json();
      if (!active || current.signal.aborted) return;
      detailList.replaceChildren();
      detailStatus.textContent = `${rowLabel(id)} 공개 프로필`;
      const entries = Object.entries(profile.fields || {});
      for (const [key, value] of entries.length ? entries : [['', null]]) {
        const term = doc.createElement('dt');
        const description = doc.createElement('dd');
        term.textContent = key ? fieldLabels[key] || key : '공개된 항목';
        description.textContent = key ? valueText(key, value) : '공개 범위로 허용된 항목이 없습니다.';
        detailList.append(term, description);
      }
      if (!shell.isOpen()) shell.show();
    } catch (error) {
      if (!active || current.signal.aborted || error.name === 'AbortError') return;
      say(error.message);
      try {
        await dialog.fire({ icon: 'error', title: '처리하지 못했습니다', text: error.message, confirmButtonText: '확인', buttonsStyling: false,
          customClass: { confirmButton: 'krds-btn medium primary' }, returnFocus: false });
      } catch {
        // The inline message already carries the failure when the dialog service is unavailable.
      }
      detailButton(id)?.focus();
    } finally {
      if (active && detailController === current) {
        detailLoading = null;
        markDetailBusy();
      }
    }
  }
  function closeDetail() {
    detailController?.abort();
    detailLoading = null;
    if (shell.isOpen()) shell.hide();
    detailList.replaceChildren();
    detailStatus.textContent = '';
    markDetailBusy();
    const target = returnId && detailButton(returnId);
    returnId = null;
    if (target?.isConnected) target.focus();
  }

  async function removeFavorite(id, origin) {
    if (!active || busy || loading) return;
    busy = true;
    render();
    let sent = false;
    const label = rowLabel(id);
    try {
      const decision = await dialog.fire({
        title: '관심 돌보미에서 해제할까요?', text: label, showCancelButton: true, confirmButtonText: '해제', cancelButtonText: '돌아가기',
      });
      if (!active || decision.isConfirmed !== true) return;
      sent = true;
      writeController = new AbortController();
      await setFavorite(doc, root.dataset.apiUrl, id, false, writeController.signal);
      if (!active) return;
      await load();
      if (active) say(`${label}을(를) 관심 돌보미에서 해제했습니다.`);
    } catch (error) {
      if (!active || error.name === 'AbortError') return;
      if (error.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (sent) {
        await load();
        if (active) say(writeErrorMessage(error.status, error.code));
      } else say('확인 창을 열지 못했습니다. 화면을 다시 불러와 주세요.');
    } finally {
      if (active) {
        busy = false;
        render();
        if (!sent && origin?.isConnected) origin.focus();
      }
    }
  }

  function submit(event) {
    event.preventDefault();
    applyFilters();
  }
  function input(event) {
    if (!debounced.has(event.target.name)) return;
    clearTimeout(debounce);
    debounce = setTimeout(applyFilters, 300);
  }
  function change(event) {
    if (!debounced.has(event.target.name)) applyFilters();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort && !sort.disabled) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-detail-close]')) closeDetail();
    const action = event.target.closest('button[data-action]');
    if (action && !action.disabled) {
      if (action.dataset.action === 'detail') showDetail(action.dataset.id);
      else removeFavorite(action.dataset.id, action);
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
  detail.addEventListener('click', click);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  applyFilters();

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    controller?.abort();
    detailController?.abort();
    writeController?.abort();
    clearTimeout(debounce);
    if (dialog?.isVisible?.()) dialog.close?.();
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    detail.removeEventListener('click', click);
    shell.destroy();
    detail.remove();
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
