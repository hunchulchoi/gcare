import { compactTime, setCell } from './table-cell.js';
/**
 * Voucher claims of the user (ICARE-39): claimable usages in a TanStack core table with row selection, an amount preview,
 * a SweetAlert2 confirmation, an idempotent submission and the user's own claims, which the user can cancel while they are SUBMITTED. All filtering and paging is done by the server.
 */
import { krdsCheck } from './krds-check.js';
import { createModalDialog } from './modal-dialog.js';
const MESSAGES = {
  VOUCHER_CLAIM_NOT_ELIGIBLE: '바우처 지원 대상자로 승인된 이용자만 청구할 수 있습니다.',
  VOUCHER_ACCOUNT_REQUIRED: '입금계좌를 먼저 등록해 주세요.',
  VOUCHER_ACCOUNT_PROOF_REQUIRED: '악성파일 검사를 통과한 계좌사본이 필요합니다. 입금계좌 화면에서 확인해 주세요.',
  VOUCHER_AMOUNT_RULE_MISSING: '적용할 금액 규칙이 아직 없습니다. 관리자에게 문의해 주세요.',
  VOUCHER_USAGE_ALREADY_CLAIMED: '이미 청구된 이용내역이 포함되어 있습니다. 목록을 다시 불러옵니다.',
  VOUCHER_USAGE_NOT_CLAIMABLE: '청구할 수 없는 이용내역이 포함되어 있습니다. 목록을 다시 불러옵니다.',
  MATCH_REQUEST_NOT_FOUND: '선택한 이용내역을 찾을 수 없습니다. 목록을 다시 불러옵니다.',
  VOUCHER_CLAIM_KEY_CONFLICT: '같은 요청 번호로 다른 내용이 전송되었습니다. 선택을 확인한 뒤 다시 청구해 주세요.',
  VOUCHER_CLAIM_NOT_CANCELLABLE: '이미 처리되었거나 취소할 수 없는 상태의 청구입니다. 청구 내역을 다시 불러옵니다.',
  VOUCHER_CLAIM_NOT_FOUND: '청구를 찾을 수 없습니다. 청구 내역을 다시 불러옵니다.',
  VOUCHER_ACCOUNT_CONSENT_REQUIRED: '입금계좌 수집·이용 동의가 필요합니다. 입금계좌 화면에서 동의 상태를 확인해 주세요.',
  INVALID_VOUCHER_CLAIM_NOTE: '메모를 확인해 주세요. 내용은 필수이며 2000자까지 입력할 수 있습니다.',
};
const STATUS_LABELS = { SUBMITTED: '제출됨', CANCELLED: '취소됨', APPROVED: '승인됨', REJECTED: '반려됨', PAID: '지급 완료' };

/** Processing result lines of an own claim: the rejection reason and the effective payout (date and amount only). Text only, never HTML. */
export function processingLines(claim) {
  const lines = [];
  if (claim?.status === 'REJECTED' && typeof claim.rejectReason === 'string' && claim.rejectReason) lines.push(`반려 사유: ${claim.rejectReason}`);
  if (claim?.payout && typeof claim.payout.paidOn === 'string' && Number.isSafeInteger(claim.payout.amount)) {
    lines.push(`지급일 ${claim.payout.paidOn} · 지급액 ${Number(claim.payout.amount).toLocaleString('ko-KR')}원`);
  }
  return lines;
}

export function registerVoucherClaims(doc, swal) {
  const root = doc.querySelector('[data-voucher-claims]');
  if (!root) return () => {};
  const view = doc.defaultView || window;
  const core = view.TableCore;
  const $ = selector => root.querySelector(selector);
  const filters = $('[data-claim-filters]'), notice = $('[data-claim-status]'), accountNotice = $('[data-account-notice]');
  const tableElement = $('[data-claimable-table]'), body = tableElement.querySelector('tbody');
  const prev = $('[data-claim-prev]'), next = $('[data-claim-next]'), pageLabel = $('[data-claim-page]');
  const form = $('[data-claim-form]'), summary = $('[data-claim-summary]'), submit = $('[data-claim-submit]');
  const selectPage = $('[data-claim-select-page]'), clearSelection = $('[data-claim-clear]'), feedback = $('[data-claim-feedback]');
  const claimsBody = $('[data-claims-table]').querySelector('tbody'), claimsNotice = $('[data-claims-status]');
  const claimsPrev = $('[data-claims-prev]'), claimsNext = $('[data-claims-next]'), claimsPage = $('[data-claims-page]');
  const modal = $('[data-claim-detail]');
  const detail = modal.querySelector('[data-claim-detail-body]');
  const detailTitle = modal.querySelector('[data-claim-detail-title]');
  const detailFeedback = modal.querySelector('[data-claim-detail-feedback]');
  // The dialog lives directly under body so the whole page can be made inert while it is open.
  doc.body?.append(modal);
  if (!core?.createTable || !swal?.fire) {
    notice.textContent = '화면 기능을 불러오지 못했습니다. 화면을 다시 불러와 주세요.';
    tableElement.setAttribute('aria-busy', 'false');
    submit.disabled = true;
    return () => {};
  }
  const dialog = swal.mixin
    ? swal.mixin({ buttonsStyling: false, confirmButtonText: '청구', cancelButtonText: '돌아가기', hideClass: { popup: '' },
        customClass: { confirmButton: 'krds-btn medium primary', cancelButton: 'krds-btn medium secondary' } })
    : swal;
  const table = core.createTable({
    columns: ['careStartAt', 'careEndAt', 'caregiverId', 'categoryCode', 'amount'].map(accessorKey => ({ accessorKey })),
    data: [], state: {}, getCoreRowModel: core.getCoreRowModel(), manualPagination: true, manualFiltering: true, manualSorting: true,
    getRowId: row => row.matchRequestId,
  });

  let active = true, locked = false, busy = false, listLoading = false, claimsLoading = false;
  let page = 0, total = 0, claimsPageIndex = 0, claimsTotal = 0, unitAmount = null, maxItems = 50, accountReady = false;
  let shownClaimId = null, detailLoadingId = null, returnClaimId = null;
  const shell = createModalDialog(doc, modal, { title: detailTitle, onEscape: () => closeDetail() });
  let listSequence = 0, claimsSequence = 0, detailSequence = 0, listRequest, claimsRequest, detailRequest, writeRequest, popup, timer;
  const selected = new Map();
  let pending = null; // { key, signature }: kept while the outcome of a sent submission is unknown
  const listeners = [];
  const on = (node, event, handler) => { node.addEventListener(event, handler); listeners.push(() => node.removeEventListener(event, handler)); };
  const won = value => `${Number(value).toLocaleString('ko-KR')}원`;
  const date = compactTime;
  const uuid = value => typeof value === 'string' && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
  const say = message => {
    feedback.textContent = message;
    if (shell.isOpen()) detailFeedback.textContent = message; else feedback.focus();
  };
  const pageSize = () => Number(filters.elements.size.value) || 20;
  const cell = (row, text) => { const td = doc.createElement('td'); td.textContent = String(text); row.append(td); return td; };

  function controls() {
    const idle = !locked && !busy;
    prev.disabled = !idle || listLoading || page === 0;
    next.disabled = !idle || listLoading || (page + 1) * pageSize() >= total;
    claimsPrev.disabled = !idle || claimsLoading || claimsPageIndex === 0;
    claimsNext.disabled = !idle || claimsLoading || (claimsPageIndex + 1) * 10 >= claimsTotal;
    selectPage.disabled = !idle || listLoading || table.getRowModel().rows.length === 0;
    clearSelection.disabled = !idle || selected.size === 0;
    submit.disabled = !idle || selected.size === 0 || !accountReady || unitAmount === null;
    for (const box of body.querySelectorAll?.('input') ?? []) box.disabled = !idle;
    for (const scope of [root, modal]) for (const button of scope.querySelectorAll?.('button[data-claim-cancel-id]') ?? []) button.disabled = !idle;
    form.setAttribute('aria-busy', String(busy));
  }
  function updateSummary() {
    summary.textContent = selected.size === 0
      ? '선택한 이용내역이 없습니다.'
      : `선택 ${selected.size}건 · 예상 청구 금액 ${unitAmount === null ? '산정 불가(금액 규칙 없음)' : won(unitAmount * selected.size)} (최대 ${maxItems}건)`;
    controls();
  }
  function lock(status) {
    locked = true; listSequence++; claimsSequence++; detailSequence++;
    listRequest?.abort(); claimsRequest?.abort(); detailRequest?.abort(); writeRequest?.abort();
    if (popup && dialog.getPopup?.() === popup) dialog.close();
    popup = null; selected.clear(); closeDetail(false);
    table.setOptions(options => ({ ...options, data: [] })); body.replaceChildren(); claimsBody.replaceChildren();
    notice.textContent = status === 401 ? '세션이 만료되었습니다. 다시 로그인해 주세요.' : '이용자 권한, 지원 대상자 승인과 필수 동의를 확인해 주세요.';
    say(notice.textContent); updateSummary();
    if (status === 401) view.location.assign(root.dataset.loginUrl);
  }
  async function getJson(url, signal) {
    const result = await fetch(url, { credentials: 'same-origin', cache: 'no-store', headers: { Accept: 'application/json' }, signal });
    if (result.status === 401 || result.status === 403) { lock(result.status); return null; }
    const data = await result.json().catch(() => null);
    return { ok: result.ok, status: result.status, data };
  }

  function renderClaimable() {
    body.replaceChildren();
    for (const row of table.getRowModel().rows) {
      const value = row.original, tr = doc.createElement('tr');
      const select = doc.createElement('td'), box = doc.createElement('input');
      box.type = 'checkbox'; box.dataset.id = value.matchRequestId; box.setAttribute('data-claim-select', '');
      box.checked = selected.has(value.matchRequestId);
      select.append(krdsCheck(doc, box, '선택', `${value.caregiverId} ${date(value.careStartAt)} 이용내역 선택`)); tr.append(select);
      setCell(cell(tr, ''), 'time', value.careStartAt); setCell(cell(tr, ''), 'time', value.careEndAt); setCell(cell(tr, ''), 'id', value.caregiverId); cell(tr, value.categoryCode);
      setCell(cell(tr, ''), 'num', value.amount === null ? '규칙 없음' : won(value.amount));
      body.append(tr);
    }
  }
  const validRow = row => row && uuid(row.matchRequestId) && typeof row.caregiverId === 'string' && Number.isSafeInteger(row.careStartAt) && Number.isSafeInteger(row.careEndAt)
    && typeof row.categoryCode === 'string' && (row.amount === null || Number.isSafeInteger(row.amount));

  async function loadClaimable() {
    if (!active || locked) return;
    const current = ++listSequence;
    listRequest?.abort(); listRequest = new AbortController();
    listLoading = true; notice.textContent = '청구 가능한 이용내역을 불러오는 중입니다.'; tableElement.setAttribute('aria-busy', 'true'); controls();
    const size = pageSize();
    try {
      const params = new URLSearchParams({ page: String(page), size: String(size), sort: filters.elements.sort.value || 'careEndAt,desc' });
      const q = (filters.elements.q.value || '').trim();
      if (q) params.set('q', q);
      const result = await getJson(`${root.dataset.claimableUrl}?${params}`, listRequest.signal);
      if (!result || !active || current !== listSequence || locked) return;
      if (!result.ok) {
        throw new Error(result.status === 403 ? MESSAGES.VOUCHER_CLAIM_NOT_ELIGIBLE : '청구 가능 목록을 불러오지 못했습니다. 다시 조회해 주세요.');
      }
      const data = result.data;
      if (!data || !Array.isArray(data.items) || data.items.length > size || !data.items.every(validRow) || !Number.isSafeInteger(data.total) || data.total < 0
          || data.page !== page || data.size !== size || !data.account || typeof data.account.ready !== 'boolean') throw new Error('목록 응답을 확인할 수 없습니다.');
      if (page > 0 && data.items.length === 0) { page = Math.max(0, Math.ceil(data.total / size) - 1); listLoading = false; return loadClaimable(); }
      total = data.total; unitAmount = Number.isSafeInteger(data.unitAmount) ? data.unitAmount : null;
      maxItems = Number.isSafeInteger(data.maxItemsPerClaim) ? data.maxItemsPerClaim : 50; accountReady = data.account.ready;
      accountNotice.textContent = accountReady ? '입금계좌와 계좌사본이 준비되었습니다.'
        : (data.account.reason === 'NO_ACCOUNT' ? MESSAGES.VOUCHER_ACCOUNT_REQUIRED : MESSAGES.VOUCHER_ACCOUNT_PROOF_REQUIRED);
      table.setOptions(options => ({ ...options, data: data.items, state: { pagination: { pageIndex: page, pageSize: size } } }));
      renderClaimable();
      notice.textContent = total === 0 ? '청구 가능한 이용내역이 없습니다. 후기를 작성한 이용내역만 청구할 수 있습니다.' : `청구 가능 ${total}건`;
      pageLabel.textContent = `${page + 1} / ${Math.max(1, Math.ceil(total / size))} 페이지`;
    } catch (error) {
      if (active && current === listSequence && !locked && error.name !== 'AbortError') {
        table.setOptions(options => ({ ...options, data: [] })); body.replaceChildren();
        notice.textContent = error.message; pageLabel.textContent = '조회하지 못했습니다.';
      }
    } finally {
      if (active && current === listSequence) { listLoading = false; tableElement.setAttribute('aria-busy', 'false'); updateSummary(); }
    }
  }

  function cancelButton(claim) {
    const button = doc.createElement('button');
    button.type = 'button'; button.className = 'krds-btn small secondary'; button.dataset.claimCancelId = claim.claimId; button.textContent = '청구 취소';
    button.setAttribute('aria-label', `${date(claim.submittedAt)} 청구 취소`);
    return button;
  }
  function renderClaims(items) {
    claimsBody.replaceChildren();
    for (const claim of items) {
      const tr = doc.createElement('tr');
      cell(tr, date(claim.submittedAt)); cell(tr, `${claim.itemCount}건`); cell(tr, won(claim.totalAmount)); cell(tr, STATUS_LABELS[claim.status] || claim.status);
      const td = doc.createElement('td'), button = doc.createElement('button');
      button.type = 'button'; button.className = 'krds-btn small tertiary'; button.dataset.claimId = claim.claimId; button.textContent = '명세 보기';
      button.setAttribute('aria-label', `${date(claim.submittedAt)} 청구 명세 보기`);
      td.append(button);
      if (claim.status === 'SUBMITTED') td.append(cancelButton(claim));
      if (claim.claimId === detailLoadingId) markDetailBusy();
      tr.append(td); claimsBody.append(tr);
    }
  }
  async function loadClaims() {
    if (!active || locked) return;
    const current = ++claimsSequence;
    claimsRequest?.abort(); claimsRequest = new AbortController();
    claimsLoading = true; claimsNotice.textContent = '청구 내역을 불러오는 중입니다.'; controls();
    try {
      const result = await getJson(`${root.dataset.claimsUrl}?${new URLSearchParams({ page: String(claimsPageIndex), size: '10', sort: 'submittedAt,desc' })}`, claimsRequest.signal);
      if (!result || !active || current !== claimsSequence || locked) return;
      const data = result.data;
      if (!result.ok || !data || !Array.isArray(data.items) || !Number.isSafeInteger(data.total) || data.items.some(item => !uuid(item.claimId) || !Number.isSafeInteger(item.totalAmount)))
        throw new Error('청구 내역을 불러오지 못했습니다. 다시 조회해 주세요.');
      if (claimsPageIndex > 0 && data.items.length === 0) { claimsPageIndex = Math.max(0, Math.ceil(data.total / 10) - 1); claimsLoading = false; return loadClaims(); }
      claimsTotal = data.total; renderClaims(data.items);
      claimsNotice.textContent = claimsTotal === 0 ? '제출한 청구가 없습니다.' : `제출한 청구 ${claimsTotal}건`;
      claimsPage.textContent = `${claimsPageIndex + 1} / ${Math.max(1, Math.ceil(claimsTotal / 10))} 페이지`;
    } catch (error) {
      if (active && current === claimsSequence && !locked && error.name !== 'AbortError') { claimsBody.replaceChildren(); claimsNotice.textContent = error.message; }
    } finally {
      if (active && current === claimsSequence) { claimsLoading = false; controls(); }
    }
  }
  const claimButton = id => [...claimsBody.querySelectorAll('button')].find(button => button.dataset.claimId === id);
  /** Only the clicked 명세 보기 button shows the loading state; the other rows stay usable. */
  function markDetailBusy() {
    for (const button of claimsBody.querySelectorAll('button')) {
      if (!button.dataset.claimId) continue;
      const on = detailLoadingId !== null && button.dataset.claimId === detailLoadingId;
      button.setAttribute('aria-busy', String(on));
      button.textContent = on ? '불러오는 중' : '명세 보기';
    }
  }
  function closeDetail(restoreFocus = true) {
    detailSequence++; detailRequest?.abort(); detailLoadingId = null; shownClaimId = null;
    if (shell.isOpen()) shell.hide();
    detail.replaceChildren(); detailFeedback.textContent = '';
    markDetailBusy();
    const target = returnClaimId && claimButton(returnClaimId);
    returnClaimId = null;
    if (restoreFocus && target?.isConnected) target.focus?.();
  }
  /** trigger is true for a click on 명세 보기 (the dialog opens after the fetch succeeds); false refreshes the open dialog in place. */
  async function showDetail(claimId, trigger = false) {
    const current = ++detailSequence;
    detailRequest?.abort(); detailRequest = new AbortController();
    if (trigger) { detailLoadingId = claimId; returnClaimId = claimId; markDetailBusy(); } else detail.textContent = '청구 명세를 불러오는 중입니다.';
    try {
      const result = await getJson(`${root.dataset.claimsUrl}/${encodeURIComponent(claimId)}`, detailRequest.signal);
      if (!result || !active || current !== detailSequence || locked) return;
      if (!result.ok || !result.data || !Array.isArray(result.data.items)) throw new Error('청구 명세를 불러오지 못했습니다.');
      const claim = result.data, list = doc.createElement('ul');
      for (const item of claim.items) {
        const li = doc.createElement('li');
        li.textContent = `${date(item.careStartAt)} ~ ${date(item.careEndAt)} · 돌보미 ${item.caregiverId} · ${won(item.lineAmount)} (금액 규칙 v${item.amountVersion})`;
        list.append(li);
      }
      const heading = doc.createElement('p');
      heading.textContent = `${STATUS_LABELS[claim.status] || claim.status} · 청구 합계 ${won(claim.totalAmount)} · ${claim.itemCount}건 · 지원 분류 ${claim.categoryCode}`
        + (Number.isSafeInteger(claim.cancelledAt) ? ` · 취소 ${date(claim.cancelledAt)}` : '');
      const results = processingLines(claim).map(text => {
        const line = doc.createElement('p');
        line.textContent = text;
        return line;
      });
      detail.replaceChildren(heading, ...results, list);
      if (claim.status === 'SUBMITTED') detail.append(cancelButton(claim));
      shownClaimId = claim.claimId;
      if (!shell.isOpen()) shell.show(); else detailTitle.focus();
    } catch (error) {
      if (active && current === detailSequence && !locked && error.name !== 'AbortError') {
        if (shell.isOpen()) detail.textContent = error.message;
        else {
          say(error.message);
          try {
            await dialog.fire({ icon: 'error', title: '처리하지 못했습니다', text: error.message, confirmButtonText: '확인', returnFocus: false });
          } catch {
            // The inline message already carries the failure when the dialog service is unavailable.
          }
          claimButton(claimId)?.focus?.();
        }
      }
    } finally {
      if (active && current === detailSequence && detailLoadingId !== null) { detailLoadingId = null; markDetailBusy(); }
    }
  }

  function toggle(box) {
    const id = box.dataset.id, row = table.getRowModel().rows.find(item => item.id === id)?.original;
    if (!row) return;
    if (box.checked) {
      if (selected.size >= maxItems) { box.checked = false; say(`한 번에 최대 ${maxItems}건까지 선택할 수 있습니다.`); return; }
      selected.set(id, row);
    } else selected.delete(id);
    updateSummary();
  }
  function selectCurrentPage() {
    for (const row of table.getRowModel().rows) {
      if (selected.size >= maxItems) { say(`한 번에 최대 ${maxItems}건까지 선택할 수 있습니다.`); break; }
      selected.set(row.id, row.original);
    }
    renderClaimable(); updateSummary();
  }
  function failureMessage(status, data) {
    if (MESSAGES[data?.code]) return MESSAGES[data.code];
    if (status === 400) return '입력 값을 확인해 주세요.';
    return '청구 결과를 확인하지 못했습니다. 아래 청구 내역을 확인한 뒤 필요하면 다시 청구해 주세요.';
  }
  async function cancelClaim(button) {
    const claimId = button.dataset.claimCancelId;
    if (!active || locked || busy || !uuid(claimId)) return;
    busy = true; controls();
    let sent = false;
    writeRequest = new AbortController();
    try {
      const token = doc.querySelector('meta[name="csrf-token"]')?.content, header = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !header) throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
      const decision = await dialog.fire({
        title: '청구를 취소할까요?',
        text: '취소하면 해당 이용내역을 다시 청구할 수 있습니다. 취소한 청구는 내역에 취소됨으로 남습니다.',
        showCancelButton: true, confirmButtonText: '청구 취소', didOpen: node => { popup = node; },
      });
      popup = null;
      if (!active || locked || decision.isConfirmed !== true) { button.focus?.(); return; }
      sent = true;
      const result = await fetch(`${root.dataset.claimsUrl}/${encodeURIComponent(claimId)}/cancel`, {
        method: 'POST', credentials: 'same-origin', signal: writeRequest.signal, headers: { Accept: 'application/json', [header]: token },
      });
      if (!active) return;
      if (result.status === 401 || result.status === 403) { lock(result.status); return; }
      const data = await result.json().catch(() => null);
      if (!active || locked) return;
      busy = false;
      if (result.status === 200 && data?.status === 'CANCELLED') {
        const refresh = [loadClaimable(), loadClaims()];
        if (shownClaimId === claimId) refresh.push(showDetail(claimId));
        await Promise.all(refresh);
        say('청구를 취소했습니다. 취소한 이용내역은 다시 청구할 수 있습니다.');
        return;
      }
      if (result.status === 409 || result.status === 404) await Promise.all([loadClaimable(), loadClaims()]);
      say(MESSAGES[data?.code] || '청구 취소 결과를 확인하지 못했습니다. 청구 내역을 확인해 주세요.');
    } catch (error) {
      if (active && !locked && error.name !== 'AbortError') {
        say(sent ? '청구 취소 결과를 확인하지 못했습니다. 청구 내역을 확인한 뒤 필요하면 다시 취소해 주세요.' : error.message);
      }
    } finally {
      if (active) { busy = false; controls(); }
    }
  }
  async function submitClaim(event) {
    event.preventDefault();
    if (!active || locked || busy || selected.size === 0 || !accountReady || !form.reportValidity()) return;
    const ids = [...selected.keys()].sort();
    const note = (form.elements.note.value || '').trim();
    const input = { matchRequestIds: ids };
    if (note) input.note = { body: note, visibility: form.elements.visibility.value };
    const signature = JSON.stringify(input);
    busy = true; controls();
    let sent = false;
    writeRequest = new AbortController();
    try {
      const token = doc.querySelector('meta[name="csrf-token"]')?.content, header = doc.querySelector('meta[name="csrf-header"]')?.content;
      if (!token || !header) throw new Error('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
      const decision = await dialog.fire({
        title: '바우처를 청구할까요?',
        text: `선택한 ${ids.length}건, 예상 금액 ${won(unitAmount * ids.length)}을 청구합니다. 제출한 청구는 처리 전까지 내 청구 내역에서 취소할 수 있고, 내용은 수정할 수 없습니다.`,
        showCancelButton: true, didOpen: node => { popup = node; },
      });
      popup = null;
      if (!active || locked || decision.isConfirmed !== true) return;
      // The same selection is retried with the same key until a definite answer arrives, so a lost response cannot create a second claim.
      if (!pending || pending.signature !== signature) pending = { key: view.crypto?.randomUUID?.() ?? globalThis.crypto.randomUUID(), signature };
      sent = true;
      const result = await fetch(root.dataset.claimsUrl, {
        method: 'POST', credentials: 'same-origin', signal: writeRequest.signal,
        headers: { Accept: 'application/json', 'Content-Type': 'application/json', 'Idempotency-Key': pending.key, [header]: token }, body: JSON.stringify(input),
      });
      if (!active) return;
      if (result.status === 401 || result.status === 403) { lock(result.status); return; }
      const data = await result.json().catch(() => null);
      if (!active || locked) return;
      if (result.status === 201 || result.status === 200) {
        pending = null; selected.clear(); form.reset();
        say(`청구를 제출했습니다. 합계 ${won(data.totalAmount)} · ${data.itemCount}건`);
        claimsPageIndex = 0; await Promise.all([loadClaimable(), loadClaims()]);
        return;
      }
      if (result.status < 500) pending = null; // a definite refusal: the next attempt is a new request
      if (result.status === 409 || result.status === 404) { selected.clear(); await Promise.all([loadClaimable(), loadClaims()]); }
      say(failureMessage(result.status, data));
    } catch (error) {
      if (active && !locked && error.name !== 'AbortError') {
        say(sent ? '청구 결과를 확인하지 못했습니다. 같은 선택으로 다시 청구하면 중복 없이 처리됩니다. 청구 내역도 확인해 주세요.' : error.message);
      }
    } finally {
      if (active) { busy = false; controls(); }
    }
  }

  on(filters, 'submit', event => { event.preventDefault(); page = 0; loadClaimable(); });
  on(filters.elements.q, 'input', () => { clearTimeout(timer); timer = setTimeout(() => { page = 0; loadClaimable(); }, 300); });
  on(filters.elements.sort, 'change', () => { page = 0; loadClaimable(); });
  on(filters.elements.size, 'change', () => { page = 0; loadClaimable(); });
  on(prev, 'click', () => { if (!prev.disabled) { page--; loadClaimable(); } });
  on(next, 'click', () => { if (!next.disabled) { page++; loadClaimable(); } });
  on(body, 'change', event => { const box = event.target?.closest?.('input[data-claim-select]'); if (box && !busy && !locked) toggle(box); });
  on(selectPage, 'click', selectCurrentPage);
  on(clearSelection, 'click', () => { selected.clear(); renderClaimable(); updateSummary(); });
  on(form, 'submit', submitClaim);
  on(claimsPrev, 'click', () => { if (!claimsPrev.disabled) { claimsPageIndex--; loadClaims(); } });
  on(claimsNext, 'click', () => { if (!claimsNext.disabled) { claimsPageIndex++; loadClaims(); } });
  on(claimsBody, 'click', event => {
    const cancel = event.target?.closest?.('button[data-claim-cancel-id]');
    if (cancel?.dataset.claimCancelId) return cancelClaim(cancel);
    const button = event.target?.closest?.('button[data-claim-id]');
    if (button && !locked && button.dataset.claimId !== detailLoadingId) showDetail(button.dataset.claimId, true);
  });
  on(detail, 'click', event => { const cancel = event.target?.closest?.('button[data-claim-cancel-id]'); if (cancel?.dataset.claimCancelId) return cancelClaim(cancel); });
  on(modal, 'click', event => { if (event.target?.closest?.('[data-claim-detail-close]')) closeDetail(); });

  updateSummary(); loadClaimable(); loadClaims();
  return () => {
    active = false; clearTimeout(timer); listSequence++; claimsSequence++; detailSequence++;
    listRequest?.abort(); claimsRequest?.abort(); detailRequest?.abort(); writeRequest?.abort();
    if (popup && dialog.getPopup?.() === popup) dialog.close();
    listeners.forEach(remove => remove()); locked = true; selected.clear(); shell.destroy(); modal.remove?.();
    table.setOptions(options => ({ ...options, data: [] })); body.replaceChildren(); claimsBody.replaceChildren();
  };
}
