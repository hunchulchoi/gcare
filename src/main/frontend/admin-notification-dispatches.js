/** Admin notification dispatch history: TanStack core table with server search/filter/sort, stats cards, attempt timeline and demo preview. */
import { DEMO_NOTICE, showDemoNotification, fetchDemoPreview } from './demo-notification.js';
import { fillCell } from './table-cell.js';
import { createRowModal } from './row-modal.js';
import { codeLabel } from './code-labels.js';
import { statusLabel as workflowLabel, businessKeyText } from './status-labels.js';

const statusLabels = {
  PENDING: '발송 대기', SENDING: '처리 중', SENT: '발송 성공', FAILED: '재시도 대기', GIVEN_UP: '발송 포기', DEMO_SENT: '데모 완료(미발송)',
};
const resultLabels = { SENT: '발송 성공', FAILED: '실패', NOT_SENT: '미발송', DEMO: '데모(미발송)' };
const channelLabels = { ALIMTALK: '알림톡', SMS: '문자' };
const kindLabel = value => codeLabel('notificationEvent', value);

const label = (map, value) => (Object.prototype.hasOwnProperty.call(map, value) ? map[value] : String(value ?? '-'));
export const statusLabel = value => label(statusLabels, value);
export const resultLabel = value => label(resultLabels, value);
export const channelLabel = value => label(channelLabels, value);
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
/** Filter parameters shared by the list and the stats call; the period is [from, to + 1 day) in local time. */
export function filterParams(state) {
  const params = new URLSearchParams();
  for (const key of ['status', 'channel', 'eventKind', 'recipientMemberId']) {
    const value = (state[key] || '').trim();
    if (value) params.set(key, value);
  }
  const q = (state.q || '').trim();
  if (q) params.set('q', q);
  const from = localDay(state.createdFrom, 0);
  const to = localDay(state.createdTo, 1);
  if (from != null) params.set('createdFrom', String(from));
  if (to != null) params.set('createdTo', String(to));
  return params;
}
export function listParams(state) {
  const params = filterParams(state);
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
export function errorMessage(status) {
  if (status === 400) return '조회 조건을 확인해 주세요.';
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '발송 이력을 불러오지 못했습니다. 다시 조회해 주세요.';
}
/** Summary lines for the stats cards: real successes and demo completions are always separate. */
export function statCards(stats) {
  const status = stats?.byStatus ?? {};
  const attempts = stats?.attemptsByResult ?? {};
  const channels = stats?.byChannel ?? {};
  return [
    ['전체 발송 건', stats?.total ?? 0],
    ['실제 발송 성공', status.SENT ?? 0], ['데모 완료(미발송)', status.DEMO_SENT ?? 0],
    ['발송 대기', status.PENDING ?? 0], ['처리 중', status.SENDING ?? 0], ['재시도 대기', status.FAILED ?? 0], ['발송 포기', status.GIVEN_UP ?? 0],
    ['알림톡 건', channels.ALIMTALK ?? 0], ['문자 건', channels.SMS ?? 0],
    ['시도: 성공', attempts.SENT ?? 0], ['시도: 데모', attempts.DEMO ?? 0], ['시도: 실패', attempts.FAILED ?? 0], ['시도: 미발송', attempts.NOT_SENT ?? 0],
  ];
}
export function processSummary(result) {
  return `처리 ${result.claimed ?? 0}건: 실제 발송 ${result.sent ?? 0}, 데모 ${result.demo ?? 0}, 재시도 대기 ${result.retrying ?? 0}, 포기 ${result.givenUp ?? 0}, 미발송 ${result.notSent ?? 0}`;
}

const columns = [
  { accessorKey: 'createdAt', header: '생성 시각', meta: { format: formatTime, kind: 'time' } },
  { accessorKey: 'businessSendKey', header: '발송 내용', enableSorting: false, meta: { format: businessKeyText } },
  { accessorKey: 'eventKind', header: '이벤트 종류', enableSorting: false, meta: { format: kindLabel } },
  { accessorKey: 'channel', header: '채널', meta: { format: channelLabel } },
  { accessorKey: 'recipientMemberId', header: '수신자 식별값', enableSorting: false, meta: { kind: 'id' } },
  { accessorKey: 'status', header: '상태', meta: { format: statusLabel } },
  { accessorKey: 'attemptCount', header: '시도 횟수', meta: { kind: 'num' } },
  { accessorKey: 'lastResultCode', header: '최근 결과', enableSorting: false, meta: { format: value => workflowLabel('resultCode', value) } },
  { id: 'actions', header: '작업', enableSorting: false, accessorFn: row => row.dispatchId },
];

export function registerAdminNotificationDispatches(doc, dialog) {
  const root = doc.querySelector('[data-admin-notification-dispatches]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const swal = dialog || view.Swal;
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
  const apiUrl = root.dataset.apiUrl;
  const form = root.querySelector('[data-table-filters]');
  const element = root.querySelector('[data-dispatch-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const statsList = root.querySelector('[data-stats-list]');
  const statsStatus = root.querySelector('[data-stats-status]');
  const detailPanel = root.querySelector('[data-detail]');
  const detailBody = detailPanel.querySelector('[data-detail-body]');
  const detailClose = detailPanel.querySelector('[data-detail-close]');
  const detailX = detailPanel.querySelector('[data-detail-x]');
  let detailOpenId = null;
  // The dialog moves under body so the page behind it can be made inert; Esc and both close buttons share closeDetail.
  const modalUi = createRowModal(doc, detailPanel, { title: detailPanel.querySelector('[data-detail-title]'), onEscape: () => closeDetail() });
  const rowButton = id => [...body.querySelectorAll('button')].find(button => button.getAttribute('data-detail-id') === id);
  function closeDetail() {
    detailSequence += 1;
    detailController?.abort();
    const id = detailOpenId;
    detailOpenId = null;
    detailBody.replaceChildren();
    modalUi.hide(active ? (id && rowButton(id)) || status : null);
  }
  const processButton = root.querySelector('[data-process-due]');
  let filters = {};
  let loading = false;
  let failed = false;
  let active = true;
  let busy = false;
  let sequence = 0;
  let statsSequence = 0;
  let detailSequence = 0;
  let controller;
  let statsController;
  let detailController;
  let previewController;
  let debounce;

  const table = core.createTable({
    columns, data: [], state: {}, rowCount: 0, getCoreRowModel: core.getCoreRowModel(),
    getRowId: row => String(row.dispatchId),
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
  let state = { ...table.initialState, sorting: [{ id: 'createdAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function actionCell(row) {
    const cell = doc.createElement('td');
    for (const [attribute, text] of [['data-detail-id', '상세'], ['data-preview-id', '내용 보기']]) {
      const button = doc.createElement('button');
      button.type = 'button';
      button.className = 'krds-btn small secondary';
      button.setAttribute(attribute, row.original.dispatchId);
      button.textContent = text;
      button.setAttribute('aria-label', `${text}: ${businessKeyText(row.original.businessSendKey)}, ${channelLabel(row.original.channel)}`);
      cell.append(button);
    }
    return cell;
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
        if (cell.column.id === 'actions') {
          tr.append(actionCell(row));
          continue;
        }
        const td = doc.createElement('td');
        const value = cell.getValue();
        fillCell(td, cell);
        tr.append(td);
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : '조건에 맞는 발송 이력이 없습니다.';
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
  async function getJson(url, signal) {
    const response = await fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal });
    if (response.status === 401) {
      view.location.assign(root.dataset.loginUrl);
      throw Object.assign(new Error('LOGIN'), { status: 401 });
    }
    if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
    return response.json();
  }

  async function load() {
    if (!active) return;
    invalidate();
    const current = sequence;
    controller = new AbortController();
    const params = listParams({ ...filters, sorting: state.sorting, ...state.pagination });
    try {
      const result = await getJson(`${apiUrl}?${params}`, controller.signal);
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

  async function loadStats() {
    if (!active) return;
    statsSequence += 1;
    const current = statsSequence;
    statsController?.abort();
    statsController = new AbortController();
    statsStatus.textContent = '통계를 불러오는 중입니다.';
    statsList.setAttribute('aria-busy', 'true');
    try {
      const stats = await getJson(`${apiUrl}/stats?${filterParams(filters)}`, statsController.signal);
      if (!active || statsSequence !== current) return;
      if (!Number.isSafeInteger(stats.total)) throw new Error('RESPONSE');
      statsList.replaceChildren();
      for (const [name, value] of statCards(stats)) {
        const item = doc.createElement('li');
        const term = doc.createElement('span');
        term.className = 'stat-name';
        term.textContent = name;
        const count = doc.createElement('strong');
        count.textContent = Number(value).toLocaleString('ko-KR');
        item.append(term, count);
        statsList.append(item);
      }
      statsStatus.textContent = '현재 조회 조건의 집계입니다. 실제 발송 성공과 데모 완료는 따로 집계합니다.';
    } catch (error) {
      if (!active || statsSequence !== current || error.name === 'AbortError') return;
      statsList.replaceChildren();
      statsStatus.textContent = `통계를 불러오지 못했습니다. ${errorMessage(error.status)}`;
    } finally {
      if (active && statsSequence === current) statsList.setAttribute('aria-busy', 'false');
    }
  }

  function line(text) {
    const item = doc.createElement('li');
    item.textContent = text;
    return item;
  }
  // The modal opens only after the detail has loaded; a failure is reported in the list status and the modal stays closed.
  async function showDetail(id, trigger) {
    detailSequence += 1;
    const current = detailSequence;
    detailController?.abort();
    detailController = new AbortController();
    modalUi.busy(trigger);
    try {
      const d = await getJson(`${apiUrl}/${encodeURIComponent(id)}`, detailController.signal);
      if (!active || detailSequence !== current) return;
      const list = doc.createElement('ul');
      list.append(
        line(`발송 내용: ${businessKeyText(d.businessSendKey)}`), line(`채널: ${channelLabel(d.channel)} / 상태: ${statusLabel(d.status)} / 시도 ${d.attemptCount}회`),
        line(`수신자 식별값: ${d.recipientMemberId} (연락처와 메시지 본문은 저장하지 않습니다)`),
        line(`생성 ${formatTime(d.createdAt)} / 다음 시도 ${formatTime(d.nextAttemptAt)}`),
      );
      if (d.fallbackOfDispatchId) list.append(line(`대체 발송 원본: ${d.fallbackOfDispatchId}`));
      for (const f of d.fallbackDispatches ?? []) list.append(line(`대체 발송: ${channelLabel(f.channel)} ${statusLabel(f.status)} (${f.dispatchId})`));
      const timeline = doc.createElement('ol');
      timeline.setAttribute('aria-label', '시도 타임라인');
      for (const a of d.attempts ?? []) {
        const parts = [`${a.attemptNo}회차`, resultLabel(a.result), workflowLabel('resultCode', a.resultCode), formatTime(a.requestedAt)];
        if (a.resultMessage) parts.push(a.resultMessage);
        if (a.vendorRef) parts.push(`업체 참조 ${a.vendorRef}`);
        if (a.parentAttemptId) parts.push('이전 시도의 재시도');
        timeline.append(line(parts.join(' · ')));
      }
      if (!timeline.children.length) timeline.append(line('아직 시도 기록이 없습니다.'));
      detailBody.replaceChildren(list, timeline);
      detailOpenId = id;
      modalUi.show();
    } catch (error) {
      if (!active || detailSequence !== current || error.name === 'AbortError') return;
      modalUi.idle();
      status.textContent = errorMessage(error.status);
    }
  }
  async function showPreview(id, trigger) {
    previewController?.abort();
    previewController = new AbortController();
    const mine = previewController;
    try {
      const preview = await fetchDemoPreview(apiUrl, id, mine.signal);
      if (!active || mine.signal.aborted) return;
      await showDemoNotification(preview, swal, doc);
    } catch (error) {
      if (!active || error.name === 'AbortError') return;
      await swal.fire({ title: DEMO_NOTICE, text: errorMessage(error.status), icon: 'error' });
    } finally {
      if (active && trigger?.isConnected) trigger.focus();
    }
  }

  async function processDue() {
    if (busy) return;
    busy = true;
    processButton.disabled = true;
    try {
      const confirm = await swal.fire({
        title: '기한이 된 발송 처리', text: `${DEMO_NOTICE}. 기한이 된 발송 건을 1회 처리합니다. 계속할까요?`, icon: 'question', showCancelButton: true,
      });
      if (!active || confirm.isConfirmed !== true) return;
      const token = doc.querySelector('meta[name="csrf-token"]')?.content;
      const header = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !header) throw Object.assign(new Error('CSRF'), { status: 0 });
      const response = await fetch(`${apiUrl}/process-due`, {
        method: 'POST', headers: { Accept: 'application/json', [header]: token }, credentials: 'same-origin', cache: 'no-store',
      });
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status });
      const result = await response.json();
      if (!active) return;
      await swal.fire({ title: DEMO_NOTICE, text: processSummary(result), icon: 'success' });
      if (active) {
        load();
        loadStats();
      }
    } catch (error) {
      if (!active) return;
      await swal.fire({ title: '처리하지 못했습니다', text: errorMessage(error.status), icon: 'error' });
    } finally {
      busy = false;
      if (active) {
        processButton.disabled = false;
        processButton.focus();
      }
    }
  }

  function validRange() {
    const to = form.elements.createdTo;
    to.setCustomValidity(form.elements.createdFrom.value && to.value && to.value < form.elements.createdFrom.value
      ? '종료일은 시작일과 같거나 이후여야 합니다.' : '');
    return form.reportValidity();
  }
  function applyFilters() {
    clearTimeout(debounce);
    if (!validRange()) return;
    filters = {};
    for (const name of ['q', 'status', 'channel', 'eventKind', 'recipientMemberId', 'createdFrom', 'createdTo']) filters[name] = form.elements[name].value;
    loadStats();
    table.setState(old => ({ ...old, pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
  }
  function submit(event) {
    event.preventDefault();
    applyFilters();
  }
  function input(event) {
    if (!['q', 'recipientMemberId'].includes(event.target.name)) return;
    clearTimeout(debounce);
    debounce = setTimeout(applyFilters, 300);
  }
  function change(event) {
    if (!['q', 'recipientMemberId'].includes(event.target.name)) applyFilters();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    const detail = event.target.closest('[data-detail-id]');
    if (detail) showDetail(detail.getAttribute('data-detail-id'), detail);
    const preview = event.target.closest('[data-preview-id]');
    if (preview) showPreview(preview.dataset.previewId, preview);
    if (event.target.closest('[data-process-due]')) processDue();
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
  detailClose.addEventListener('click', closeDetail);
  detailX.addEventListener('click', closeDetail);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  processButton.disabled = false;
  applyFilters();

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    statsSequence += 1;
    detailSequence += 1;
    controller?.abort();
    statsController?.abort();
    detailController?.abort();
    previewController?.abort();
    clearTimeout(debounce);
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    detailClose.removeEventListener('click', closeDetail);
    detailX.removeEventListener('click', closeDetail);
    modalUi.destroy();
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
