import { showDemoNotification } from './demo-notification.js';
import { fillCell, personText } from './table-cell.js';
import { krdsCheck } from './krds-check.js';
import { codeLabel } from './code-labels.js';

/** Admin activity-report and satisfaction-review registration view: TanStack core table with server search/filter/sort and a manual reminder action. */
const statusLabels = {
  BOTH_PENDING: '양측 미등록', CAREGIVER_PENDING: '돌보미 실적 대기', USER_PENDING: '사용자 후기 대기',
  MATCH_COMPLETED: '정상 완료', MATCH_UNUSED: '미이용 종결', DISPUTED_ACTIVITY: '진술 불일치(활동/미이용)', DISPUTED_USAGE: '진술 불일치(미활동/이용)',
};
const activityNames = { ACTIVE: '활동', INACTIVE: '미활동' };
const usageNames = { USED: '이용', UNUSED: '미이용' };

export function reportingStatusLabel(value) {
  return Object.prototype.hasOwnProperty.call(statusLabels, value) ? statusLabels[value] : String(value ?? '-');
}
export function activityLabel(report) {
  if (!report?.registered) return '미등록';
  const name = activityNames[report.activityFlag] ?? String(report.activityFlag ?? '-');
  return report.inactiveReasonCode ? `${name} (${codeLabel('inactiveReason', report.inactiveReasonCode)})` : name;
}
export function reviewLabel(review) {
  if (!review?.registered) return '미등록';
  const name = usageNames[review.usageFlag] ?? String(review.usageFlag ?? '-');
  if (review.score != null) return `${name} (${review.score}점)`;
  return review.unusedReasonCode ? `${name} (${codeLabel('unusedReason', review.unusedReasonCode)})` : name;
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
/** Builds query parameters; care end dates are local calendar days converted to an epoch range [from, to + 1 day). */
export function reviewListParams(state) {
  const params = new URLSearchParams();
  const q = (state.q || '').trim();
  if (q) params.set('q', q);
  if (state.activityReport) params.set('activityReport', state.activityReport);
  if (state.review) params.set('review', state.review);
  if (state.mismatch === 'true') params.set('mismatch', 'true');
  const from = localDay(state.careEndFrom, 0);
  const to = localDay(state.careEndTo, 1);
  if (from != null) params.set('careEndFrom', String(from));
  if (to != null) params.set('careEndTo', String(to));
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
/** A row can be reminded unless both the activity report and a completed review are already registered. */
export function reminderEligible(row) {
  const report = row?.activityReport?.registered === true;
  const review = row?.satisfactionReview?.registered === true && row.satisfactionReview.completed === true;
  return !(report && review);
}
const skipLabels = {
  ALREADY_NOTIFIED: '오늘 이미 안내한', ALREADY_REGISTERED: '이미 등록되어 있는',
  NOT_ENDED: '돌봄이 아직 끝나지 않은', NOT_FOUND_OR_NOT_CONFIRMED: '확정 상태가 아닌',
};
export function reminderSummary(data) {
  const parts = Object.entries(data.skippedByReason || {}).filter(([key]) => Object.prototype.hasOwnProperty.call(skipLabels, key))
    .map(([key, count]) => `${skipLabels[key]} ${count}건`);
  return `독려 안내 ${data.created}건을 기록했습니다.${parts.length ? ` 건너뜀: ${parts.join(', ')}.` : ''}`;
}
export function reminderErrorMessage(status) {
  if (status === 400) return '선택한 매칭을 확인해 주세요.';
  if (status === 403) return '관리자 권한이 필요합니다.';
  if (status === 409) return '같은 안내가 동시에 기록되었습니다. 목록을 다시 조회해 주세요.';
  return '독려 안내를 기록하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}
export function errorMessage(status) {
  if (status === 400) return '검색어와 돌봄 종료 기간 조건을 확인해 주세요.';
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '실적·후기 내역을 불러오지 못했습니다. 다시 조회해 주세요.';
}

const columns = [
  { accessorKey: 'matchRequestId', header: '신청 식별자', enableSorting: false, meta: { kind: 'id' } },
  { id: 'member', header: '이용자', enableSorting: false, accessorFn: row => personText(row.memberName, row.memberId) },
  { id: 'caregiver', header: '돌보미', enableSorting: false, accessorFn: row => personText(row.caregiverName, row.caregiverId) },
  { accessorKey: 'careStartAt', header: '돌봄 시작', meta: { format: formatTime, kind: 'time' } },
  { accessorKey: 'careEndAt', header: '돌봄 종료', meta: { format: formatTime, kind: 'time' } },
  { id: 'activityReport', header: '돌보미 실적', enableSorting: false, accessorFn: row => activityLabel(row.activityReport) },
  { id: 'satisfactionReview', header: '이용자 후기', enableSorting: false, accessorFn: row => reviewLabel(row.satisfactionReview) },
  { accessorKey: 'reportingStatus', header: '통합 상태', enableSorting: false, meta: { format: reportingStatusLabel } },
  { accessorKey: 'mismatch', header: '진술 불일치', enableSorting: false, meta: { format: value => (value === true ? '불일치' : '-') } },
];

export function registerAdminActivityReviews(doc, swal) {
  const root = doc.querySelector('[data-admin-activity-reviews]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  swal = swal || view.Swal;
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
  const element = root.querySelector('[data-activity-reviews-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const quick = Array.from(root.querySelectorAll('[data-quick-filter]'));
  const remind = root.querySelector('[data-remind]');
  let filters = { q: '', activityReport: '', review: '', mismatch: '', careEndFrom: '', careEndTo: '' };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let controller;
  let debounce;
  let sending = false;
  let writeController;
  const selected = new Set();

  const table = core.createTable({
    columns, data: [], state: {}, rowCount: 0, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => String(row.matchRequestId),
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
  let state = { ...table.initialState, sorting: [{ id: 'careEndAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function syncQuick() {
    for (const button of quick) button.setAttribute('aria-pressed', String(form.elements[button.dataset.quickFilter].value === button.dataset.value));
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
      const pick = doc.createElement('td');
      const box = doc.createElement('input');
      box.type = 'checkbox';
      box.dataset.remindSelect = String(row.original.matchRequestId);
      box.checked = selected.has(box.dataset.remindSelect);
      box.disabled = sending || !reminderEligible(row.original);
      pick.append(krdsCheck(doc, box, '선택', `${row.original.matchRequestId} 독려 대상 선택`));
      tr.append(pick);
      for (const cell of row.getVisibleCells()) {
        const td = doc.createElement('td');
        const value = cell.getValue();
        if (cell.column.id === 'mismatch' && value === true) {
          const badge = doc.createElement('span');
          badge.className = 'consent-badge';
          badge.textContent = '불일치';
          td.append(badge);
          tr.append(td);
          continue;
        }
        fillCell(td, cell);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length + 1;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : '조건에 맞는 돌봄 종료 확정 매칭이 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    updateRemind();
    previous.disabled = loading || failed || !table.getCanPreviousPage();
    next.disabled = loading || failed || !table.getCanNextPage();
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요'
      : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
  }

  function updateRemind() {
    remind.disabled = loading || failed || sending || selected.size === 0;
  }
  function csrfHeaders() {
    const token = doc.querySelector('meta[name="csrf-token"]')?.content;
    const name = doc.querySelector('meta[name="csrf-header"]')?.content;
    if (!token || !name) throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
    return { Accept: 'application/json', 'Content-Type': 'application/json', [name]: token };
  }
  async function sendReminders() {
    if (!active || sending || selected.size === 0) return;
    const ids = Array.from(selected);
    sending = true;
    render();
    try {
      const choice = await swal.fire({
        title: '독려 발송', icon: 'question', showCancelButton: true, confirmButtonText: '독려 기록', cancelButtonText: '취소', returnFocus: false,
        text: `선택한 ${ids.length}건에서 실적 또는 후기가 없는 당사자에게 독려 안내를 기록합니다. 데모 버전에서는 실제로 발송되지 않으며, 같은 매칭·당사자에게는 하루 한 번만 기록합니다.`,
      });
      if (!active || choice?.isConfirmed !== true) return;
      writeController = new AbortController();
      const response = await fetch(root.dataset.remindUrl, {
        method: 'POST', credentials: 'same-origin', headers: csrfHeaders(), body: JSON.stringify({ matchRequestIds: ids }), signal: writeController.signal,
      });
      if (!active) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) throw new Error(reminderErrorMessage(response.status));
      const data = await response.json();
      if (!active) return;
      if (!data || !Number.isSafeInteger(data.created) || !Array.isArray(data.notificationPreviews)) throw new Error('응답을 확인할 수 없습니다. 목록을 다시 조회해 주세요.');
      selected.clear();
      await load();
      if (!active) return;
      status.textContent = reminderSummary(data);
      const previews = data.notificationPreviews.filter(preview => preview && typeof preview === 'object' && typeof preview.title === 'string').slice(0, 2);
      for (const preview of previews) {
        if (!active) break;
        await showDemoNotification(preview, swal, doc);
      }
    } catch (error) {
      if (active && error.name !== 'AbortError') status.textContent = error.message;
    } finally {
      sending = false;
      if (active) {
        render();
        status.focus();
      }
    }
  }

  function invalidate() {
    sequence += 1;
    selected.clear();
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
    const params = reviewListParams({ ...filters, sorting: state.sorting, ...state.pagination });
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
      status.textContent = error.status === 401 ? '다시 로그인해 주세요.' : errorMessage(error.status);
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
  }

  function validRange() {
    const to = form.elements.careEndTo;
    to.setCustomValidity(form.elements.careEndFrom.value && to.value && to.value < form.elements.careEndFrom.value
      ? '종료일은 시작일과 같거나 이후여야 합니다.' : '');
    return form.reportValidity();
  }
  function applyFilters() {
    clearTimeout(debounce);
    if (!validRange()) return;
    filters = {
      q: form.elements.q.value, activityReport: form.elements.activityReport.value, review: form.elements.review.value, mismatch: form.elements.mismatch.value,
      careEndFrom: form.elements.careEndFrom.value, careEndTo: form.elements.careEndTo.value,
    };
    syncQuick();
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
  function pick(event) {
    const id = event.target?.dataset?.remindSelect;
    if (!id) return;
    if (event.target.checked) selected.add(id);
    else selected.delete(id);
    updateRemind();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-remind]')) sendReminders();
    const shortcut = event.target.closest('[data-quick-filter]');
    if (shortcut) {
      const select = form.elements[shortcut.dataset.quickFilter];
      select.value = select.value === shortcut.dataset.value ? '' : shortcut.dataset.value;
      applyFilters();
    }
  }

  const headerRow = doc.createElement('tr');
  const selectHeader = doc.createElement('th');
  selectHeader.scope = 'col';
  selectHeader.textContent = '선택';
  headerRow.append(selectHeader);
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
  body.addEventListener('change', pick);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  for (const button of quick) button.disabled = false;
  applyFilters();

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    controller?.abort();
    writeController?.abort();
    clearTimeout(debounce);
    body.removeEventListener('change', pick);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
