import { createRowModal } from './row-modal.js';
import { downloadResponse } from './file-transfer.js';
import { showDemoNotification } from './demo-notification.js';
import { fillCell, personText, setCell, categoryText as categoryLabel } from './table-cell.js';
import { krdsCheck } from './krds-check.js';

/**
 * Administrator voucher claim view: TanStack core table with server filters, a detail panel, proof download and a CSV export of the same filters,
 * plus claim processing (approve, reject with a reason, bulk approve of selected rows, payout record and correction). Every write waits for a
 * SweetAlert2 confirmation, sends the CSRF header, locks the controls while it runs and re-fetches the list afterwards.
 */
const statusLabels = { SUBMITTED: '제출됨', CANCELLED: '취소됨', APPROVED: '승인됨', REJECTED: '반려됨', PAID: '지급 완료' };
const BULK_MAX = 100;
const PROCESS_MESSAGES = {
  VOUCHER_CLAIM_STATE_CONFLICT: '청구 상태가 이미 바뀌어 처리할 수 없습니다. 목록을 다시 조회했습니다.',
  VOUCHER_CLAIM_NOT_FOUND: '청구를 찾을 수 없습니다.',
  INVALID_VOUCHER_CLAIM_REJECTION: '반려 사유를 500자 이하로 입력해 주세요.',
  INVALID_VOUCHER_CLAIM_NOTE: '업무 메모를 확인해 주세요.',
  INVALID_VOUCHER_CLAIM_BULK: `일괄 승인은 중복 없이 최대 ${BULK_MAX}건까지 선택할 수 있습니다.`,
  INVALID_VOUCHER_PAYOUT: '지급일(오늘 이전), 지급액, 이체 참조번호를 확인해 주세요.',
  VOUCHER_PAYOUT_DIFFERENCE_REASON_REQUIRED: '지급액이 청구 금액과 달라 차액 사유가 필요합니다.',
  VOUCHER_PAYOUT_KEY_CONFLICT: '같은 요청 번호에 다른 내용이 있습니다. 상세를 다시 열어 주세요.',
  VOUCHER_CLAIM_WRITE_CONFLICT: '동시에 다른 처리가 있었습니다. 목록을 다시 조회해 주세요.',
};

/** Message for a failed processing call; unknown codes fall back to a generic text by HTTP status. */
export function processErrorMessage(status, code) {
  if (Object.prototype.hasOwnProperty.call(PROCESS_MESSAGES, code)) return PROCESS_MESSAGES[code];
  if (status === 403) return '관리자 권한이 필요합니다.';
  return '처리 결과를 확인하지 못했습니다. 목록을 다시 조회해 확인해 주세요.';
}
/** Payout is stored as the claim total or with a difference reason; the reason is only needed when the amount differs from the total. */
export function payoutNeedsReason(total, amountText) {
  return Number(amountText) !== Number(total);
}
/** Builds the payout request body from the form values, or returns {error} with a message for the first invalid value. */
export function payoutBody(values, total) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(values.paidOn || '')) return { error: '지급일을 입력해 주세요.' };
  const amount = Number(values.amount);
  if (!Number.isSafeInteger(amount) || amount < 1) return { error: '지급액은 1원 이상의 정수로 입력해 주세요.' };
  const body = { paidOn: values.paidOn, amount };
  const reference = (values.transferReference || '').trim();
  if (reference) {
    if (reference.length > 64) return { error: '이체 참조번호는 64자 이하로 입력해 주세요.' };
    body.transferReference = reference;
  }
  if (payoutNeedsReason(total, amount)) {
    const reason = (values.differenceReason || '').trim();
    if (!reason) return { error: '지급액이 청구 금액과 달라 차액 사유를 입력해야 합니다.' };
    if (reason.length > 500) return { error: '차액 사유는 500자 이하로 입력해 주세요.' };
    body.differenceReason = reason;
  }
  return { body };
}
/** One-line result of a bulk approval. */
export function bulkSummary(data) {
  const counts = {};
  for (const row of data?.results ?? []) counts[row.result] = (counts[row.result] || 0) + 1;
  const parts = [`승인 ${(counts.APPROVED || 0).toLocaleString('ko-KR')}건`];
  if (counts.ALREADY_APPROVED) parts.push(`이미 승인 ${counts.ALREADY_APPROVED}건`);
  if (counts.CONFLICT) parts.push(`상태가 달라 제외 ${counts.CONFLICT}건`);
  if (counts.NOT_FOUND) parts.push(`찾을 수 없음 ${counts.NOT_FOUND}건`);
  return `일괄 승인 결과: ${parts.join(', ')}.`;
}
/** Summary line of the list: counts include cancelled claims, item count and amount do not. */
export function summaryText(summary) {
  const by = summary?.byStatus && typeof summary.byStatus === 'object'
    ? Object.entries(summary.byStatus).filter(([, value]) => value.claimCount > 0).map(([key, value]) => `${statusLabel(key)} ${Number(value.claimCount).toLocaleString('ko-KR')}건 ${formatMoney(value.amountSum)}`).join(', ')
    : '';
  return `조회 조건 합계: 청구 ${Number(summary.claimCount).toLocaleString('ko-KR')}건(취소 포함), 명세 ${Number(summary.itemCount).toLocaleString('ko-KR')}건, 금액 ${formatMoney(summary.amountSum)}(취소 제외).`
    + (by ? ` 상태별: ${by}.` : '') + ' 엑셀(CSV)도 같은 조건을 따릅니다.';
}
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
  { accessorKey: 'claimId', header: '청구 번호', enableSorting: false, meta: { kind: 'id' } },
  { id: 'member', header: '청구자', enableSorting: false, accessorFn: row => personText(row.memberName, row.memberId) },
  { accessorKey: 'submittedAt', header: '제출 시각', meta: { format: formatTime, kind: 'time' } },
  { id: 'category', accessorFn: row => categoryLabel(row.categoryName, row.categoryCode), header: '지원 분류', enableSorting: false },
  { accessorKey: 'itemCount', header: '명세 건수', meta: { kind: 'num' } },
  { accessorKey: 'totalAmount', header: '청구 금액', meta: { format: formatMoney, kind: 'num' } },
  { accessorKey: 'status', header: '상태', enableSorting: false, meta: { format: statusLabel } },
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
  const bulkButton = root.querySelector('[data-bulk-approve]');
  const panel = root.querySelector('[data-claim-detail]');
  const actions = panel.querySelector('[data-detail-actions]');
  const payoutForm = panel.querySelector('[data-payout-form]');
  const differenceField = payoutForm.querySelector('[data-payout-difference]');
  const detailStatus = panel.querySelector('[data-detail-status]');
  const detailTitle = panel.querySelector('[data-detail-title]');
  let openId = null;
  // The dialog moves under body so the page behind it can be made inert; Esc and both close buttons share closeDetail.
  const modalUi = createRowModal(doc, panel, { title: detailTitle, onEscape: () => closeDetail() });
  const rowButton = id => [...body.querySelectorAll('button')].find(button => button.dataset.openDetail === id);
  /** Messages for work done inside the open modal go to the modal's own status; otherwise to the list status. */
  const noteTarget = () => (modalUi.isOpen() ? detailStatus : status);
  let filters = { q: '', status: '', memberId: '', categoryCode: '', submittedFrom: '', submittedTo: '' };
  let loading = false;
  let failed = false;
  let active = true;
  let sequence = 0;
  let detailSequence = 0;
  let exporting = false;
  let acting = false;
  let currentDetail = null;
  let payoutAttempt = null;
  let actionController;
  const selected = new Map();
  const selectPage = doc.createElement('input');
  selectPage.type = 'checkbox';
  selectPage.dataset.selectPage = '';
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
      const pick = doc.createElement('td');
      if (row.original.status === 'SUBMITTED') {
        const box = doc.createElement('input');
        box.type = 'checkbox';
        box.dataset.selectClaim = row.original.claimId;
        box.checked = selected.has(row.original.claimId);
        box.disabled = acting;
        pick.append(krdsCheck(doc, box, '선택', `청구 ${row.original.claimId} 선택`));
      } else pick.textContent = '-';
      tr.append(pick);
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
        tr.append(fillCell(doc.createElement('td'), c));
      }
      body.append(tr);
    }
    if (!rows.length) {
      const tr = doc.createElement('tr');
      const td = doc.createElement('td');
      td.colSpan = columns.length + 2;
      td.textContent = loading ? '조회 중입니다.' : failed ? '목록을 불러오지 못했습니다. 다시 조회해 주세요.' : '조건에 맞는 바우처 청구가 없습니다.';
      tr.append(td);
      body.append(tr);
    }
    element.setAttribute('aria-busy', String(loading));
    exportButton.disabled = loading || exporting;
    bulkButton.disabled = loading || failed || acting || selected.size === 0;
    bulkButton.textContent = selected.size ? `선택 승인 (${selected.size}건)` : '선택 승인';
    const submitted = rows.filter(row => row.original.status === 'SUBMITTED');
    selectPage.disabled = acting || loading || submitted.length === 0;
    selectPage.checked = submitted.length > 0 && submitted.every(row => selected.has(row.original.claimId));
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
    selected.clear();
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
      summaryLabel.textContent = summaryText(result.summary);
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
    currentDetail = null;
    const id = openId;
    openId = null;
    for (const selector of ['[data-detail-header]', '[data-detail-account]', '[data-detail-proofs]', '[data-detail-notes]', '[data-detail-payouts]', '[data-detail-items] tbody']) panel.querySelector(selector).replaceChildren();
    actions.hidden = true;
    payoutForm.hidden = true;
    detailStatus.textContent = '';
    modalUi.hide(active ? (id && rowButton(id)) || status : null);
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
  // The modal opens only after the detail has loaded; with the modal already open (after an action) the content is refreshed in place.
  async function openDetail(claimId, trigger) {
    detailSequence += 1;
    const current = detailSequence;
    const refresh = modalUi.isOpen();
    detailController?.abort();
    detailController = new AbortController();
    opener = trigger;
    if (refresh) detailStatus.textContent = '상세를 불러오는 중입니다.';
    else modalUi.busy(trigger);
    const report = text => {
      modalUi.idle();
      (modalUi.isOpen() ? detailStatus : status).textContent = text;
    };
    try {
      const response = await fetchJson(`${root.dataset.apiUrl}/${encodeURIComponent(claimId)}`, detailController.signal);
      if (!active || current !== detailSequence) return;
      if (!response.ok) {
        report(response.status === 404 ? '청구를 찾을 수 없습니다.' : errorMessage(response.status));
        return;
      }
      const detail = await response.json();
      if (!active || current !== detailSequence) return;
      for (const selector of ['[data-detail-header]', '[data-detail-account]', '[data-detail-proofs]', '[data-detail-notes]', '[data-detail-payouts]', '[data-detail-items] tbody']) panel.querySelector(selector).replaceChildren();
      actions.hidden = true;
      payoutForm.hidden = true;
      renderDetail(detail);
      currentDetail = detail;
      openId = claimId;
      renderProcessing(detail);
      detailStatus.textContent = '상세를 불러왔습니다. 계좌번호와 예금주는 마스킹된 값만 표시합니다.';
      modalUi.show();
      await loadNotes(detail.workNotes, current);
    } catch (error) {
      if (active && current === detailSequence && error.name !== 'AbortError') report('상세를 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.');
    }
  }
  /** Category name with the code in parentheses; admins need the code. */
  function categoryText(name, code) {
    return name ? `${name} (${code})` : code;
  }
  function renderDetail(detail) {
    fill(panel.querySelector('[data-detail-header]'), [['청구 번호', detail.claimId], ['청구자', personText(detail.memberName, detail.memberId)], ['상태', statusLabel(detail.status)], ['제출 시각', formatTime(detail.submittedAt)],
      ['지원 분류', categoryText(detail.categoryName, detail.categoryCode)], ['지원 유효기간', `${detail.eligibleValidFrom || '-'} ~ ${detail.eligibleValidTo || '-'}`], ['대상자 확인일', detail.eligibleCheckedOn],
      ['명세 건수', detail.itemCount], ['청구 금액', formatMoney(detail.totalAmount)],
      ...(detail.decidedAt ? [['승인·반려 시각', formatTime(detail.decidedAt)]] : []), ...(detail.rejectReason ? [['반려 사유', detail.rejectReason]] : []),
      ...(detail.payout ? [['유효 지급', `${detail.payout.paidOn} · ${formatMoney(detail.payout.amount)} (청구 금액과의 차이 ${formatMoney(detail.payout.difference)})`]] : [])]);
    const itemTable = panel.querySelector('[data-detail-items]');
    const head = doc.createElement('tr');
    for (const title of ['신청 식별자', '돌보미', '돌봄 시작', '돌봄 종료', '지원 분류', '금액 규칙 버전', '명세 금액']) {
      const th = doc.createElement('th');
      th.scope = 'col';
      th.textContent = title;
      head.append(th);
    }
    itemTable.querySelector('thead').replaceChildren(head);
    itemTable.querySelector('tbody').replaceChildren(...detail.items.map(item => {
      const tr = doc.createElement('tr');
      tr.append(setCell(doc.createElement('td'), 'id', item.matchRequestId), cell(personText(item.caregiverName, item.caregiverId)), cell(formatTime(item.careStartAt)), cell(formatTime(item.careEndAt)), cell(categoryText(item.categoryName, item.categoryCode)), cell(item.amountVersion), cell(formatMoney(item.lineAmount)));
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

  // ---- claim processing

  function today() {
    const now = new Date();
    const pad = number => String(number).padStart(2, '0');
    return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`;
  }
  function csrfHeaders() {
    const token = doc.querySelector('meta[name="csrf-token"]')?.content;
    const name = doc.querySelector('meta[name="csrf-header"]')?.content;
    if (!token || !name) throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
    return { Accept: 'application/json', 'Content-Type': 'application/json', [name]: token };
  }
  async function send(url, body, extra = {}) {
    actionController = new AbortController();
    const response = await fetch(url, { method: 'POST', credentials: 'same-origin', cache: 'no-store', headers: { ...csrfHeaders(), ...extra }, body: JSON.stringify(body ?? {}), signal: actionController.signal });
    if (response.status === 401) {
      view.location.assign(root.dataset.loginUrl);
      throw Object.assign(new Error('LOGIN'), { name: 'AbortError' });
    }
    const data = await response.json().catch(() => null);
    return { response, data };
  }
  function lockControls() {
    for (const button of actions.querySelectorAll('button')) button.disabled = acting;
    for (const control of payoutForm.querySelectorAll('input, textarea, button')) control.disabled = acting;
  }
  /** Runs one write at a time; a second click while it runs does nothing. */
  async function runAction(task) {
    if (!active || acting) return;
    acting = true;
    render();
    lockControls();
    try {
      await task();
    } catch (error) {
      if (active && error.name !== 'AbortError') noteTarget().textContent = error.message;
    } finally {
      acting = false;
      if (active) {
        render();
        lockControls();
        noteTarget().focus();
      }
    }
  }
  async function showPreviews(data) {
    const previews = (data?.notificationPreviews ?? []).filter(preview => preview && typeof preview === 'object' && typeof preview.title === 'string').slice(0, 2);
    for (const preview of previews) {
      if (!active) break;
      await showDemoNotification(preview, swal, doc);
    }
  }
  /** Re-fetches the list and, when the claim is still open in the detail panel, the detail. */
  async function refreshAfter(claimId) {
    await load();
    if (active && claimId && modalUi.isOpen() && currentDetail?.claimId === claimId) await openDetail(claimId, opener);
  }
  async function finish(outcome, claimId, success) {
    if (!active) return false;
    const { response, data } = outcome;
    if (!response.ok) {
      noteTarget().textContent = processErrorMessage(response.status, data?.code);
      if (response.status === 409 || response.status === 404) await refreshAfter(claimId);
      return false;
    }
    await refreshAfter(claimId);
    if (!active) return true;
    noteTarget().textContent = data?.changed === false ? '이미 처리된 청구입니다. 새 기록은 만들지 않았습니다.' : success;
    await showPreviews(data);
    return true;
  }
  async function approveClaim(claimId, trigger) {
    const choice = await swal.fire({
      title: '청구 승인', icon: 'question', showCancelButton: true, confirmButtonText: '승인', cancelButtonText: '취소', returnFocus: false,
      text: '이 청구를 승인합니다. 청구자에게 승인 알림이 기록되며 데모 버전에서는 실제로 발송되지 않습니다.',
    });
    if (!active || choice?.isConfirmed !== true) {
      trigger?.focus();
      return;
    }
    await finish(await send(`${root.dataset.apiUrl}/${encodeURIComponent(claimId)}/approve`, {}), claimId, '청구를 승인했습니다.');
  }
  async function rejectClaim(claimId, trigger) {
    const choice = await swal.fire({
      title: '청구 반려', icon: 'warning', input: 'textarea', inputLabel: '반려 사유(필수, 500자 이하)', inputAttributes: { maxlength: '500', 'aria-label': '반려 사유' },
      showCancelButton: true, confirmButtonText: '반려', cancelButtonText: '취소', returnFocus: false,
      inputValidator: value => (!value || !value.trim() ? '반려 사유를 입력해 주세요.' : undefined),
    });
    if (!active || choice?.isConfirmed !== true) {
      trigger?.focus();
      return;
    }
    const reason = String(choice.value ?? '').trim();
    if (!reason) return;
    await finish(await send(`${root.dataset.apiUrl}/${encodeURIComponent(claimId)}/reject`, { reason }), claimId, '청구를 반려했습니다. 반려 사유는 청구자에게 표시됩니다.');
  }
  async function approveSelected(trigger) {
    const ids = [...selected.keys()];
    if (ids.length === 0) return;
    if (ids.length > BULK_MAX) {
      status.textContent = PROCESS_MESSAGES.INVALID_VOUCHER_CLAIM_BULK;
      return;
    }
    const choice = await swal.fire({
      title: '선택한 청구 일괄 승인', icon: 'question', showCancelButton: true, confirmButtonText: '일괄 승인', cancelButtonText: '취소', returnFocus: false,
      text: `선택한 ${ids.length}건을 승인합니다. 이미 승인됐거나 상태가 바뀐 청구는 건별로 제외됩니다.`,
    });
    if (!active || choice?.isConfirmed !== true) {
      trigger?.focus();
      return;
    }
    const { response, data } = await send(`${root.dataset.apiUrl}/approvals`, { claimIds: ids });
    if (!active) return;
    if (!response.ok || !Array.isArray(data?.results)) {
      status.textContent = processErrorMessage(response.status, data?.code);
      return;
    }
    selected.clear();
    await refreshAfter(currentDetail?.claimId);
    if (!active) return;
    status.textContent = bulkSummary(data);
    await showPreviews(data);
  }
  function syncDifference() {
    if (!currentDetail) return;
    const differs = payoutNeedsReason(currentDetail.totalAmount, payoutForm.elements.amount.value);
    differenceField.hidden = !differs;
    payoutForm.elements.differenceReason.required = differs;
  }
  function renderProcessing(detail) {
    const submitted = detail.status === 'SUBMITTED';
    actions.hidden = !submitted;
    const payable = detail.status === 'APPROVED' || detail.status === 'PAID';
    payoutForm.hidden = !payable;
    if (payable) {
      payoutForm.querySelector('[data-payout-title]').textContent = detail.status === 'PAID' ? '지급 정정 기록 추가' : '지급 기록';
      payoutForm.querySelector('[data-payout-note]').textContent = detail.status === 'PAID'
        ? '기존 지급 기록은 수정하지 않고 새 기록이 추가되며 가장 최근 기록이 유효합니다. 청구자에게 새 알림은 가지 않습니다.'
        : `기록하면 청구가 지급 완료가 됩니다. 지급액 기본값은 청구 금액 ${formatMoney(detail.totalAmount)}입니다. 실제 송금은 이 화면에서 하지 않습니다.`;
      payoutForm.elements.paidOn.value = detail.payout?.paidOn ?? today();
      payoutForm.elements.paidOn.max = today();
      payoutForm.elements.amount.value = String(detail.payout?.amount ?? detail.totalAmount);
      payoutForm.elements.transferReference.value = '';
      payoutForm.elements.differenceReason.value = '';
      payoutAttempt = null;
      syncDifference();
    }
    const list = panel.querySelector('[data-detail-payouts]');
    list.replaceChildren();
    for (const payout of detail.payouts ?? []) {
      const li = doc.createElement('li');
      li.textContent = `${payout.sequenceNo}차 · 지급일 ${payout.paidOn} · ${formatMoney(payout.amount)} · ${payout.effective ? '유효' : '대체됨'}`
        + (payout.transferReference ? ` · 참조 ${payout.transferReference}` : '') + (payout.differenceReason ? ` · 차액 사유: ${payout.differenceReason}` : '')
        + ` · ${payout.actorMemberId} · ${formatTime(payout.createdAt)}`;
      list.append(li);
    }
    if (!list.children.length) {
      const li = doc.createElement('li');
      li.textContent = '지급 기록이 없습니다.';
      list.append(li);
    }
    lockControls();
  }
  async function submitPayout(event) {
    event.preventDefault();
    if (!active || acting || !currentDetail || !payoutForm.reportValidity()) return;
    const detail = currentDetail;
    const result = payoutBody({
      paidOn: payoutForm.elements.paidOn.value, amount: payoutForm.elements.amount.value,
      transferReference: payoutForm.elements.transferReference.value, differenceReason: payoutForm.elements.differenceReason.value,
    }, detail.totalAmount);
    if (result.error) {
      noteTarget().textContent = result.error;
      return;
    }
    const correction = detail.status === 'PAID';
    await runAction(async () => {
      const choice = await swal.fire({
        title: correction ? '지급 정정 기록 추가' : '지급 기록', icon: 'question', showCancelButton: true, confirmButtonText: '기록', cancelButtonText: '취소', returnFocus: false,
        text: `${result.body.paidOn} · ${formatMoney(result.body.amount)}${correction ? '을 새 정정 기록으로 추가합니다. 기존 기록은 그대로 남습니다.' : '을 지급으로 기록합니다. 청구가 지급 완료가 되고 청구자에게 알림이 기록됩니다.'}`,
      });
      if (!active || choice?.isConfirmed !== true) {
        detailTitle.focus();
        return;
      }
      const signature = JSON.stringify([detail.claimId, result.body]);
      if (!payoutAttempt || payoutAttempt.signature !== signature) payoutAttempt = { signature, key: view.crypto?.randomUUID?.() ?? globalThis.crypto.randomUUID() };
      const attempt = payoutAttempt;
      let outcome;
      try {
        outcome = await send(`${root.dataset.apiUrl}/${encodeURIComponent(detail.claimId)}/payouts`, result.body, { 'Idempotency-Key': attempt.key });
      } catch (error) {
        if (error.name !== 'AbortError') error.message = '지급 기록 결과를 확인하지 못했습니다. 상세를 다시 열어 확인한 뒤 필요하면 같은 내용으로 다시 시도해 주세요.';
        throw error;
      }
      if (outcome.response.status < 500) payoutAttempt = null;
      await finish(outcome, detail.claimId, correction ? '정정 기록을 추가했습니다.' : '지급을 기록했습니다.');
    });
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
  function selection(event) {
    const box = event.target.closest?.('[data-select-claim]');
    if (box) {
      if (box.checked) {
        if (selected.size >= BULK_MAX) {
          box.checked = false;
          status.textContent = PROCESS_MESSAGES.INVALID_VOUCHER_CLAIM_BULK;
          return;
        }
        const row = table.getRowModel().rows.find(item => item.id === box.dataset.selectClaim);
        if (row) selected.set(row.id, row.original);
      } else selected.delete(box.dataset.selectClaim);
      render();
    } else if (event.target.closest?.('[data-select-page]')) {
      for (const row of table.getRowModel().rows) {
        if (row.original.status !== 'SUBMITTED') continue;
        if (selectPage.checked && selected.size < BULK_MAX) selected.set(row.id, row.original);
        else if (!selectPage.checked) selected.delete(row.id);
      }
      render();
    }
  }
  function payoutInput(event) {
    if (event.target.closest?.('[data-payout-form]')) syncDifference();
  }
  function click(event) {
    const sort = event.target.closest('[data-sort]');
    if (sort) table.getColumn(sort.dataset.sort).toggleSorting(undefined, false);
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-export]')) exportCsv();
    if (event.target.closest('[data-detail-close], [data-detail-x]')) closeDetail();
    const approve = event.target.closest('[data-action-approve]');
    if (approve && currentDetail) runAction(() => approveClaim(currentDetail.claimId, approve));
    const reject = event.target.closest('[data-action-reject]');
    if (reject && currentDetail) runAction(() => rejectClaim(currentDetail.claimId, reject));
    const bulk = event.target.closest('[data-bulk-approve]');
    if (bulk) runAction(() => approveSelected(bulk));
    const open = event.target.closest('[data-open-detail]');
    if (open) openDetail(open.dataset.openDetail, open);
    const proof = event.target.closest('[data-proof-url]');
    if (proof) downloadProof(proof.dataset.proofUrl, proof);
  }

  const headerRow = doc.createElement('tr');
  const pickHeader = doc.createElement('th');
  pickHeader.scope = 'col';
  pickHeader.append(krdsCheck(doc, selectPage, '전체 선택', '현재 페이지의 제출됨 청구 전체 선택'));
  headerRow.append(pickHeader);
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
  root.addEventListener('change', selection);
  root.addEventListener('input', payoutInput);
  // The dialog lives under body, so its clicks and inputs no longer bubble to root.
  panel.addEventListener('click', click);
  panel.addEventListener('input', payoutInput);
  payoutForm.addEventListener('submit', submitPayout);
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
    root.removeEventListener('change', selection);
    root.removeEventListener('input', payoutInput);
    panel.removeEventListener('click', click);
    panel.removeEventListener('input', payoutInput);
    modalUi.destroy();
    payoutForm.removeEventListener('submit', submitPayout);
    actionController?.abort();
    selected.clear();
    table.setOptions(options => ({ ...options, data: [] }));
  };
}
