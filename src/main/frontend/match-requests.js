/** Match request lists for users (own applications) and caregivers (received applications): TanStack core table with server filters, search, sort and decision/confirm actions. */
import { formatTime } from './care-demand-snapshots.js';
import { WORK_NOTE_MAX, WORK_NOTE_VISIBILITY, workNoteInputError } from './work-notes.js';
import { showDemoNotification } from './demo-notification.js';
import { compactTime, fillColumnCell } from './table-cell.js';
import { fillStatusCell } from './match-status.js';

export const stateLabels = { REQUESTED: '요청 중', APPROVED: '승인', CONFIRMED: '확정', CANCELLED: '취소' };
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const errorCodes = {
  MATCH_SCHEDULE_CONFLICT: '이미 확정된 다른 일정과 겹쳐 확정할 수 없습니다. 일정을 확인해 주세요.',
  MATCH_ALREADY_CONFIRMED: '같은 아이와 일정으로 이미 확정된 매칭이 있어 확정할 수 없습니다.',
  MATCH_NOT_CONFIRMABLE: '현재 상태에서는 확정할 수 없습니다. 목록을 다시 확인해 주세요.',
  MATCH_NOT_CANCELLABLE: '요청 중인 신청만 취소할 수 있습니다. 목록을 다시 확인해 주세요.',
  MATCH_NOT_CONFIRMED_CANCELLABLE: '확정된 매칭만 취소할 수 있습니다. 목록을 다시 확인해 주세요.',
  MATCH_CANCEL_AFTER_START: '돌봄이 시작된 뒤에는 직접 취소할 수 없습니다. 관리자에게 문의해 주세요.',
  MATCH_VOUCHER_CLAIMED: '바우처가 청구된 이용내역이라 취소할 수 없습니다. 관리자에게 문의해 주세요.',
  INVALID_MATCH_CANCEL: '취소 사유를 500자 이하로 입력해 주세요.',
  INVALID_MATCH_NOTE: '메모 내용과 공개 범위를 확인해 주세요.',
  MATCH_NOTE_CONFLICT: '이미 같은 단계에 다른 내용의 메모가 기록되어 있습니다. 업무 기록을 확인해 주세요.',
  SENSITIVE_DATA_UNAVAILABLE: '상세 정보를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요. 계속되면 관리자에게 문의해 주세요.',
};

/**
 * Detail dialog content for the final confirmed caregiver, built from text nodes only (values are never parsed as HTML).
 * Returns null when the response is not the expected shape.
 */
export function buildSensitiveDetails(doc, value) {
  if (!value || typeof value !== 'object' || !Array.isArray(value.children) || value.children.length > 100) return null;
  const root = doc.createElement('div');
  root.style.textAlign = 'left';
  const notice = doc.createElement('p');
  notice.textContent = '이 정보는 보호되는 정보이며 열람 기록이 남습니다. 돌봄 목적 외에 사용하거나 다른 곳에 옮겨 적지 마세요.';
  root.append(notice);
  const line = (parent, label, text) => {
    const p = doc.createElement('p');
    p.textContent = `${label}: ${text == null || text === '' ? '-' : String(text)}`;
    parent.append(p);
  };
  line(root, '상세주소', value.addressDetail);
  value.children.forEach((child, index) => {
    const group = doc.createElement('section');
    const heading = doc.createElement('h3');
    heading.textContent = `아이 ${index + 1}`;
    group.append(heading);
    const data = child || {};
    for (const [label, key] of [['관계', 'relation'], ['출생 연월', 'birthYearMonth'], ['알레르기', 'allergy'], ['복약', 'medication'], ['장애·질환', 'disabilityDisease'], ['유의사항', 'notes']]) {
      line(group, label, data[key]);
    }
    root.append(group);
  });
  return root;
}

/**
 * Optional memo fields shown in the confirmation dialog. Built from text nodes only. An empty memo means no note is sent.
 * Sensitive-content patterns are deliberately not blocked (policy undecided); the dialog only warns.
 */
export function buildNoteForm(doc, prefix) {
  const root = doc.createElement('div');
  root.className = 'match-note-form';
  root.style.textAlign = 'left';
  const label = doc.createElement('label');
  label.htmlFor = `${prefix}-body`;
  label.textContent = '업무 기록 메모 (선택)';
  const body = doc.createElement('textarea');
  body.id = `${prefix}-body`;
  body.name = 'body';
  body.rows = 4;
  body.maxLength = WORK_NOTE_MAX;
  body.className = 'krds-input';
  body.style.width = '100%';
  body.setAttribute('aria-describedby', `${prefix}-warning`);
  const group = doc.createElement('fieldset');
  const legend = doc.createElement('legend');
  legend.textContent = '공개 범위';
  group.append(legend);
  const radios = {};
  for (const [value, text] of Object.entries(WORK_NOTE_VISIBILITY)) {
    const wrap = doc.createElement('div');
    wrap.className = 'krds-form-check';
    const radio = doc.createElement('input');
    radio.type = 'radio';
    radio.name = `${prefix}-visibility`;
    radio.id = `${prefix}-${value}`;
    radio.value = value;
    radio.checked = value === 'PUBLIC';
    const radioLabel = doc.createElement('label');
    radioLabel.htmlFor = radio.id;
    radioLabel.textContent = text;
    wrap.append(radio, radioLabel);
    group.append(wrap);
    radios[value] = radio;
  }
  const warning = doc.createElement('p');
  warning.id = `${prefix}-warning`;
  warning.textContent = '공개 메모는 상대 당사자에게 보입니다. 연락처·상세주소·아이 민감정보 등 개인정보를 적지 마세요. 저장 후에는 수정·삭제할 수 없습니다.';
  root.append(label, body, group, warning);
  return { element: root, focusTarget: body, read: () => ({ body: body.value, visibility: radios.INTERNAL.checked ? 'INTERNAL' : 'PUBLIC' }) };
}
export const CANCEL_REASON_MAX = 500;
/** Required reason field of the confirmed-match cancellation dialog (text nodes only). */
export function buildReasonField(doc, prefix) {
  const root = doc.createElement('div');
  root.style.textAlign = 'left';
  const label = doc.createElement('label');
  label.htmlFor = `${prefix}-reason`;
  label.textContent = `취소 사유 (필수, ${CANCEL_REASON_MAX}자 이하)`;
  const reason = doc.createElement('textarea');
  reason.id = `${prefix}-reason`;
  reason.name = 'reason';
  reason.rows = 3;
  reason.maxLength = CANCEL_REASON_MAX;
  reason.className = 'krds-input';
  reason.style.width = '100%';
  reason.setAttribute('aria-required', 'true');
  root.append(label, reason);
  return { element: root, focusTarget: reason, read: () => String(reason.value ?? '').trim() };
}
/** Early feedback for the cancellation reason; the server validates it again. */
export function reasonError(reason) {
  if (!reason) return '취소 사유를 입력해 주세요.';
  return reason.length > CANCEL_REASON_MAX ? `취소 사유는 ${CANCEL_REASON_MAX}자 이하로 입력해 주세요.` : null;
}
/** A confirmed match can be cancelled by its party until the care starts. */
export function canConfirmedCancel(row, now = Date.now()) {
  return row.status === 'CONFIRMED' && Number.isSafeInteger(row.careStartAt) && row.careStartAt > now;
}
/** The note to send with a transition: null when the memo is empty, an error message when invalid. */
export function noteFromInput(input) {
  if (!input || !String(input.body ?? '').trim()) return { note: null };
  const error = workNoteInputError(input);
  return error ? { error } : { note: { body: input.body, visibility: input.visibility } };
}
/** Demo notification previews of an action response: at most two well-formed objects. */
export function responsePreviews(value) {
  return Array.isArray(value?.notificationPreviews)
    ? value.notificationPreviews.filter(preview => preview && typeof preview === 'object' && typeof preview.title === 'string').slice(0, 2) : [];
}

function localDay(value, offset) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value || '');
  return match ? new Date(Number(match[1]), Number(match[2]) - 1, Number(match[3]) + offset).getTime() : null;
}
/** Query parameters; the care-period dates are local calendar days converted to the overlap range [from, to + 1 day). */
export function matchListParams(state) {
  const params = new URLSearchParams();
  const q = (state.q || '').trim();
  if (q) params.set('q', q);
  if (state.status) params.set('status', state.status);
  const from = localDay(state.from, 0);
  const to = localDay(state.to, 1);
  if (from != null) params.set('from', String(from));
  if (to != null) params.set('to', String(to));
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}
/** A side may confirm while the request is open (REQUESTED/APPROVED) and its own confirmation is missing. */
export function canConfirm(row, side) {
  return (row.status === 'REQUESTED' || row.status === 'APPROVED') && row[`${side}Confirmed`] === false;
}
export function matchErrorMessage(status, code) {
  if (code && Object.prototype.hasOwnProperty.call(errorCodes, code)) return errorCodes[code];
  if (status === 400) return '조회 조건(검색어, 기간, 정렬)을 확인해 주세요.';
  if (status === 403) return '이용 권한과 필수 동의를 확인해 주세요.';
  if (status === 404) return '신청을 찾을 수 없습니다. 목록을 다시 확인해 주세요.';
  if (status === 409) return '현재 처리할 수 없는 상태입니다. 목록을 다시 확인해 주세요.';
  return '처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}
function validRow(row) {
  return !!row && uuidPattern.test(row.matchRequestId) && typeof row.caregiverId === 'string' && row.caregiverId.length <= 255
    && (row.displayLabel == null || typeof row.displayLabel === 'string')
    && Object.prototype.hasOwnProperty.call(stateLabels, row.status)
    && Number.isSafeInteger(row.careStartAt) && Number.isSafeInteger(row.careEndAt) && row.careEndAt > row.careStartAt
    && !Number.isNaN(new Date(row.createdAt).getTime())
    && typeof row.userConfirmed === 'boolean' && typeof row.caregiverConfirmed === 'boolean'
    && (row.confirmDeadlineAt == null || Number.isSafeInteger(row.confirmDeadlineAt))
    && row.max === 3 && Number.isInteger(row.activeCount) && row.activeCount >= 0 && row.activeCount <= 3
    && Number.isInteger(row.remainingSlots) && row.remainingSlots >= 0 && row.remainingSlots <= 3;
}
const confirmAction = side => ({
  key: 'confirm', label: '확정', path: 'confirm', eligible: row => canConfirm(row, side),
  title: '이 신청을 확정할까요?', text: '상대방도 확정하면 매칭이 최종 확정됩니다. 확정 후에는 취소·변경이 제한될 수 있습니다.',
  done: value => (value.status === 'CONFIRMED' ? '양측 확정이 완료되어 매칭이 최종 확정되었습니다.' : '확정했습니다. 상대방의 확정을 기다립니다.'),
});
// ICARE-27: a party cancels a CONFIRMED match with a required reason until the care starts (same path under both resources).
const confirmedCancelAction = {
  key: 'confirmed-cancel', label: '확정 취소', path: 'confirmed-cancel', needsReason: true, eligible: row => canConfirmedCancel(row), expect: 'CANCELLED',
  title: '확정된 매칭을 취소할까요?', text: '취소하면 확정된 일정이 해제되고 상대방에게 알림이 기록됩니다. 돌봄이 시작된 뒤에는 직접 취소할 수 없습니다.',
  done: () => '확정된 매칭을 취소했습니다.',
};
const configs = {
  user: {
    root: '[data-match-requests]', side: 'user', csrfOnList: false, partyHeader: '돌보미', partyFallback: '돌보미', empty: '조건에 맞는 신청 내역이 없습니다.',
    actions: [
      { key: 'cancel', label: '신청 취소', path: 'cancel', eligible: row => row.status === 'REQUESTED', expect: 'CANCELLED',
        title: '이 신청을 취소할까요?', done: () => '신청을 취소했습니다.' },
      confirmAction('user'),
      confirmedCancelAction,
    ],
  },
  caregiver: {
    root: '[data-caregiver-match-requests]', side: 'caregiver', csrfOnList: true, partyHeader: '이용자', partyFallback: '이용자', empty: '조건에 맞는 받은 신청이 없습니다.',
    actions: [
      { key: 'approve', label: '승인', path: 'approve', eligible: row => row.status === 'REQUESTED', expect: 'APPROVED',
        title: '이 신청을 승인할까요?', done: () => '신청을 승인했습니다.' },
      { key: 'decline', label: '거절', path: 'decline', eligible: row => row.status === 'REQUESTED', expect: 'CANCELLED',
        title: '이 신청을 거절할까요?', done: () => '신청을 거절했습니다.' },
      confirmAction('caregiver'),
      confirmedCancelAction,
      // Read-only: shows the snapshot's sensitive details to the final confirmed caregiver; each successful view is recorded server-side.
      { key: 'details', label: '상세 정보 보기', view: true, eligible: row => row.status === 'CONFIRMED' && row.userConfirmed && row.caregiverConfirmed },
    ],
  },
};

export function confirmationLabel(row) {
  if (row.status === 'CANCELLED') return '-';
  return `이용자 ${row.userConfirmed ? '확정' : '미확정'} / 돌보미 ${row.caregiverConfirmed ? '확정' : '미확정'}`;
}

function register(config, doc, dialog) {
  const root = doc.querySelector(config.root);
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const status = root.querySelector('[data-table-status]');
  const feedback = root.querySelector('[data-table-feedback]');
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
  const element = root.querySelector('[data-match-table]');
  const body = element.querySelector('tbody');
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const columns = [
    { accessorKey: 'createdAt', header: '신청일시', meta: { format: compactTime, kind: 'time' } },
    { accessorKey: 'displayLabel', header: config.partyHeader, enableSorting: false },
    { accessorKey: 'careStartAt', header: '시작 일시', meta: { format: compactTime, kind: 'time' } },
    { accessorKey: 'careEndAt', header: '종료 일시', enableSorting: false, meta: { format: compactTime, kind: 'time' } },
    { accessorKey: 'status', header: '진행 상태', enableSorting: false },
    { id: 'deadline', header: '확정 마감', enableSorting: false },
    { id: 'confirmation', header: '양측 확정', enableSorting: false },
    { id: 'slots', header: '활성/최대', enableSorting: false },
    { accessorKey: 'remainingSlots', header: '잔여', enableSorting: false },
    { id: 'actions', header: '관리', enableSorting: false },
  ];
  let filters = { q: '', status: '', from: '', to: '' };
  let loading = false;
  let failed = false;
  let locked = false;
  let busy = false;
  let active = true;
  let sequence = 0;
  let controller;
  let writeController;
  let debounce;
  let popup = null;
  let demoOpen = false;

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
  let state = { ...table.initialState, sorting: [{ id: 'createdAt', desc: true }],
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function say(message) {
    feedback.textContent = message;
    feedback.focus();
  }
  function closePopup() {
    if (popup && dialog.getPopup?.() === popup) dialog.close?.();
    popup = null;
  }
  function controls() {
    const idle = !locked && !busy && !loading;
    form.elements.size.disabled = locked || busy;
    retry.disabled = locked || busy;
    previous.disabled = !idle || failed || !table.getCanPreviousPage();
    next.disabled = !idle || failed || !table.getCanNextPage();
    for (const button of body.querySelectorAll('button')) button.disabled = !idle || failed;
  }
  function partyLabel(row) {
    return typeof row.displayLabel === 'string' && row.displayLabel ? row.displayLabel : config.partyFallback;
  }
  function cell(tr, text) {
    const td = doc.createElement('td');
    td.textContent = text;
    tr.append(td);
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
    const rows = locked ? [] : table.getRowModel().rows;
    for (const tableRow of rows) {
      const row = tableRow.original;
      const tr = doc.createElement('tr');
      for (const column of table.getAllLeafColumns()) {
        if (column.id === 'confirmation') cell(tr, confirmationLabel(row));
        else if (column.id === 'deadline') cell(tr, row.status === 'APPROVED' && row.confirmDeadlineAt ? compactTime(row.confirmDeadlineAt) : '-').className = 'cell-date';
        else if (column.id === 'displayLabel') cell(tr, partyLabel(row));
        else if (column.id === 'status') fillStatusCell(doc, cell(tr, ''), row);
        else if (column.id === 'slots') cell(tr, `${row.activeCount} / ${row.max}`);
        else if (column.id === 'actions') {
          const td = doc.createElement('td');
          const available = config.actions.filter(action => action.eligible(row));
          if (!available.length && !root.dataset.notesUrl) td.textContent = '—';
          for (const action of available) {
            const button = doc.createElement('button');
            button.type = 'button';
            button.className = 'krds-btn small ' + (action.key === 'confirm' ? 'primary' : 'tertiary');
            button.dataset.matchAction = action.key;
            button.dataset.id = row.matchRequestId;
            button.textContent = action.label;
            button.setAttribute('aria-label', `${partyLabel(row)} ${compactTime(row.careStartAt)} 신청 ${action.label}`);
            td.append(button);
          }
          if (root.dataset.notesUrl) {
            const link = doc.createElement('a');
            link.className = 'krds-btn small secondary';
            link.href = `${root.dataset.notesUrl}/${encodeURIComponent(row.matchRequestId)}/work-notes`;
            link.textContent = '업무 기록';
            link.setAttribute('aria-label', `${partyLabel(row)} ${compactTime(row.careStartAt)} 신청 업무 기록`);
            td.append(link);
          }
          tr.append(td);
        } else {
          const value = row[column.id];
          fillColumnCell(cell(tr, ''), column, value);
        }
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = cell(tr, loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : config.empty);
      td.colSpan = columns.length;
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    pageLabel.textContent = loading ? '조회 중' : failed ? '조회 결과 확인 필요'
      : `${state.pagination.pageIndex + 1} / ${Math.max(1, table.getPageCount())} 페이지`;
    controls();
  }
  function lock(code) {
    locked = true;
    sequence += 1;
    controller?.abort();
    closePopup();
    table.setOptions(options => ({ ...options, data: [], rowCount: 0 }));
    status.textContent = code === 401 ? '세션이 만료되었습니다. 다시 로그인해 주세요.' : '이용 권한과 필수 동의를 확인해 주세요.';
    render();
    if (code === 401) view.location.assign(root.dataset.loginUrl);
  }
  function csrfHeaders() {
    const token = doc.querySelector('meta[name="csrf-token"]')?.content;
    const name = doc.querySelector('meta[name="csrf-header"]')?.content;
    if (!token || !name) throw Object.assign(new Error('CSRF'), { csrf: true });
    return { Accept: 'application/json', [name]: token };
  }
  /** Reads a JSON error code without trusting its shape. */
  async function errorCode(response) {
    try {
      const body = await response.json();
      return typeof body?.code === 'string' ? body.code : null;
    } catch {
      return null;
    }
  }

  async function load() {
    if (!active || locked) return false;
    sequence += 1;
    controller?.abort();
    const current = sequence;
    controller = new AbortController();
    loading = true;
    failed = false;
    table.setOptions(options => ({ ...options, data: [], rowCount: 0 }));
    status.textContent = '조회 중입니다.';
    render();
    const params = matchListParams({ ...filters, sorting: state.sorting, ...state.pagination });
    let ok = false;
    try {
      const headers = config.csrfOnList ? csrfHeaders() : { Accept: 'application/json' };
      const response = await fetch(`${root.dataset.apiUrl}?${params}`, { headers, credentials: 'same-origin', cache: 'no-store', signal: controller.signal });
      if (!active || sequence !== current) return false;
      if (response.status === 401 || response.status === 403) {
        lock(response.status);
        return false;
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status, code: await errorCode(response) });
      const result = await response.json();
      if (!active || sequence !== current) return false;
      if (!result || !Array.isArray(result.items) || result.items.length > state.pagination.pageSize || !result.items.every(validRow)
          || !Number.isSafeInteger(result.total) || result.total < 0
          || result.page !== state.pagination.pageIndex || result.size !== state.pagination.pageSize) {
        throw new Error('RESPONSE');
      }
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        loading = false;
        table.setPageIndex(lastPage);
        return false;
      }
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = `조회 결과 ${result.total.toLocaleString('ko-KR')}건입니다.`;
      ok = true;
    } catch (error) {
      if (!active || sequence !== current || error.name === 'AbortError') return false;
      failed = true;
      status.textContent = error.csrf ? '보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.'
        : error.message === 'RESPONSE' ? '목록 응답을 확인할 수 없습니다. 다시 조회해 주세요.' : matchErrorMessage(error.status, error.code);
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
    return ok;
  }

  async function runAction(action, id, origin) {
    const row = table.getRowModel().rows.find(candidate => candidate.id === id)?.original;
    if (!active || busy || loading || locked || failed || !row || !action.eligible(row)) return;
    busy = true;
    controls();
    let sent = false;
    let confirmed = false;
    writeController = new AbortController();
    try {
      const headers = csrfHeaders();
      let decision;
      const form = buildNoteForm(doc, `match-note-${action.key}`);
      const content = doc.createElement('div');
      const summary = doc.createElement('p');
      summary.textContent = `${formatTime(row.careStartAt)} ~ ${formatTime(row.careEndAt)}${action.text ? ` · ${action.text}` : ''}`;
      const reasonField = action.needsReason ? buildReasonField(doc, `match-reason-${action.key}`) : null;
      content.append(summary);
      if (reasonField) content.append(reasonField.element);
      content.append(form.element);
      try {
        decision = await dialog.fire({
          title: action.title, html: content, showCancelButton: true, returnFocus: false,
          didOpen: node => { popup = node; (reasonField || form).focusTarget.focus?.(); },
          // The reason and memo are validated while the dialog is open so a mistake keeps the text instead of sending a failing request.
          preConfirm: () => {
            const reason = reasonField ? reasonField.read() : null;
            const reasonProblem = reasonField ? reasonError(reason) : null;
            const checked = reasonProblem ? { error: reasonProblem } : noteFromInput(form.read());
            if (checked.error) {
              dialog.showValidationMessage?.(checked.error);
              return false;
            }
            return reasonField ? { ...checked, reason } : checked;
          },
        });
      } finally {
        popup = null;
      }
      if (!active || locked || decision?.isConfirmed !== true) return;
      const note = decision.value?.note ?? null;
      const reason = action.needsReason ? decision.value?.reason : null;
      if (action.needsReason && !reason) return;
      confirmed = true;
      sent = true;
      const payload = reason ? { reason, ...(note ? { note } : {}) } : note ? { note } : null;
      const writeHeaders = payload ? { ...headers, 'Content-Type': 'application/json' } : headers;
      const response = await fetch(`${root.dataset.apiUrl}/${encodeURIComponent(id)}/${action.path}`, {
        method: 'POST', credentials: 'same-origin', headers: writeHeaders, signal: writeController.signal,
        ...(payload ? { body: JSON.stringify(payload) } : {}),
      });
      if (!active) return;
      if (response.status === 401 || response.status === 403) {
        lock(response.status);
        return;
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status, code: await errorCode(response) });
      const value = await response.json();
      if (!active || locked) return;
      if (!value || value.matchRequestId !== id || !Object.prototype.hasOwnProperty.call(stateLabels, value.status)
          || (action.expect && value.status !== action.expect)) throw new Error('RESPONSE');
      const loaded = await load();
      // Demo build: show what the counterpart would be notified; nothing is actually sent.
      for (const preview of responsePreviews(value)) {
        if (!active || locked) break;
        demoOpen = true;
        try {
          await showDemoNotification(preview, dialog, doc);
        } finally {
          demoOpen = false;
        }
      }
      if (active && !locked) say(action.done(value) + (loaded ? '' : ' 목록 조회는 실패했습니다. 다시 조회해 주세요.'));
    } catch (error) {
      if (!active || locked || error.name === 'AbortError') return;
      const message = error.csrf ? '보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.'
        : error.message === 'RESPONSE' ? '처리 응답을 확인할 수 없습니다.' : matchErrorMessage(error.status, error.code);
      if (sent) {
        await load();
        if (active && !locked) say(`처리 결과와 현재 목록을 확인해 주세요. ${message}`);
      } else say(message);
    } finally {
      if (active) {
        busy = false;
        controls();
        if (!confirmed && origin?.isConnected) origin.focus();
      }
    }
  }

  async function showDetails(id, origin) {
    const row = table.getRowModel().rows.find(candidate => candidate.id === id)?.original;
    const action = config.actions.find(candidate => candidate.view);
    if (!active || busy || loading || locked || failed || !row || !action?.eligible(row)) return;
    busy = true;
    controls();
    writeController = new AbortController();
    try {
      const response = await fetch(`${root.dataset.apiUrl}/${encodeURIComponent(id)}/sensitive-details/views`, {
        method: 'POST', credentials: 'same-origin', cache: 'no-store', headers: csrfHeaders(), signal: writeController.signal,
      });
      if (!active) return;
      if (response.status === 401 || response.status === 403) {
        lock(response.status);
        return;
      }
      if (!response.ok) throw Object.assign(new Error('HTTP'), { status: response.status, code: await errorCode(response) });
      let content = buildSensitiveDetails(doc, await response.json());
      if (!active || locked) return;
      if (!content) throw new Error('RESPONSE');
      try {
        await dialog.fire({
          title: '상세 정보', html: content, confirmButtonText: '닫기', returnFocus: false,
          didOpen: node => { popup = node; },
        });
      } finally {
        popup = null;
        content = null;
      }
      if (active && origin?.isConnected) origin.focus();
    } catch (error) {
      if (!active || locked || error.name === 'AbortError') return;
      say(error.csrf ? '보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.'
        : error.message === 'RESPONSE' ? '상세 정보 응답을 확인할 수 없습니다.'
          : error.status === 404 ? '상세 정보를 볼 수 없는 신청입니다. 목록을 다시 확인해 주세요.' : matchErrorMessage(error.status, error.code));
    } finally {
      if (active) {
        busy = false;
        controls();
      }
    }
  }

  function validRange() {
    const to = form.elements.to;
    to.setCustomValidity(form.elements.from.value && to.value && to.value < form.elements.from.value ? '종료일은 시작일과 같거나 이후여야 합니다.' : '');
    return form.reportValidity();
  }
  function applyFilters() {
    clearTimeout(debounce);
    if (locked || busy || !validRange()) return;
    filters = { q: form.elements.q.value, status: form.elements.status.value, from: form.elements.from.value, to: form.elements.to.value };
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
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort && !busy && !locked) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]') && !previous.disabled) table.previousPage();
    if (event.target.closest('[data-table-next]') && !next.disabled) table.nextPage();
    if (event.target.closest('[data-table-retry]') && !retry.disabled) applyFilters();
    const button = event.target.closest('[data-match-action]');
    if (button && !button.disabled) {
      const action = config.actions.find(candidate => candidate.key === button.dataset.matchAction);
      if (action?.view) showDetails(button.dataset.id, button);
      else if (action) runAction(action, button.dataset.id, button);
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

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    controller?.abort();
    writeController?.abort();
    clearTimeout(debounce);
    closePopup();
    if (demoOpen) dialog.close?.();
    form.removeEventListener('submit', submit);
    form.removeEventListener('input', input);
    form.removeEventListener('change', change);
    root.removeEventListener('click', click);
    body.replaceChildren();
    table.setOptions(options => ({ ...options, data: [] }));
  };
}

export const registerMatchRequests = (doc, dialog) => register(configs.user, doc, dialog);
export const registerCaregiverMatchRequests = (doc, dialog) => register(configs.caregiver, doc, dialog);
