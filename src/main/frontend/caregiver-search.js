/** USER caregiver search: caregiver cards driven by TanStack core state with server search/filter/sort/paging, public profile detail and match request action. */
import { formatTime } from './admin-activity-reviews.js';
import { codeLabel } from './code-labels.js';
import { fillSelect } from './code-controls.js';
import { fieldLabels,setFavorite, writeErrorMessage } from './favorite-caregivers.js';
import { buildCard } from './caregiver-cards.js';
import { createModalDialog } from './modal-dialog.js';

const filterNames = ['q', 'regionCode', 'careType', 'qualification', 'ageBand', 'maxHourlyRate'];
const debounced = new Set(['q', 'qualification', 'maxHourlyRate']);
const matchMessages = {
  MATCH_LIMIT_REACHED: '같은 자녀·일정에 요청할 수 있는 돌보미는 최대 3명입니다. 기존 요청을 취소한 뒤 다시 시도해 주세요.',
  DUPLICATE_MATCH_REQUEST: '이미 이 돌보미에게 같은 일정으로 요청했습니다.',
  MATCH_SCHEDULE_CONFLICT: '이 돌보미는 해당 일정에 이미 확정된 다른 돌봄이 있어 요청할 수 없습니다.',
  MATCH_CAREGIVER_NOT_ELIGIBLE: '이 돌보미는 현재 승인 상태가 아니어서 요청할 수 없습니다. 목록을 다시 조회해 주세요.',
  MATCH_ALREADY_CONFIRMED: '같은 자녀·일정의 돌봄이 이미 확정되어 새 요청을 할 수 없습니다.',
};

const codeGroups = { regionCodes: 'region', careTypes: 'careType', availableAgeBands: 'ageBand', gender: 'gender' };

export function fieldText(key, value) {
  if (value == null || value === '' || (Array.isArray(value) && !value.length)) return '-';
  const group = codeGroups[key];
  if (Array.isArray(value)) return value.map(item => group ? codeLabel(group, item) : String(item)).join(', ');
  if (group) return codeLabel(group, value);
  if (key === 'desiredHourlyRate' && typeof value === 'number') return `${value.toLocaleString('ko-KR')}원`;
  if (typeof value === 'boolean') return value ? '가능' : '불가';
  return String(value);
}
export function approvalText(approval) {
  return approval?.validUntil ? `${approval.validUntil}까지 유효` : '승인됨 (종료일 없음)';
}
/** Public satisfaction summary: average with review count, or a shortage notice. Never shows review text. */
export function satisfactionText(summary) {
  if (!summary || !Number.isSafeInteger(summary.count) || summary.count < 0) return '-';
  if (summary.insufficient === true && summary.average == null) return `후기 부족 (${summary.count}건)`;
  if (summary.insufficient === false && typeof summary.average === 'number') return `평균 ${summary.average.toFixed(1)} (${summary.count}건)`;
  return '-';
}
export function availabilityText(value) {
  if (value === 'DECLARED') return '기간 전체 가능 일정 등록';
  if (value === 'NOT_DECLARED') return '가능 일정 미등록 (충돌 없음)';
  return '기간 미지정';
}
export function errorMessage(status, code) {
  if (status === 400) return code === 'INVALID_CAREGIVER_PERIOD'
    ? '돌봄 기간은 시작과 종료를 함께 입력하고 종료를 시작보다 늦게 입력해 주세요.' : '검색 조건을 확인해 주세요.';
  if (status === 403) return '이용자 권한과 필수 동의를 확인해 주세요.';
  if (status === 404) return '선택한 돌봄 수요 사본을 찾을 수 없습니다. 수요를 다시 선택해 주세요.';
  if (status === 503 && code === 'CAREGIVER_SEARCH_POOL_LIMIT') return '검색 대상이 너무 많습니다. 조건을 더 좁혀 주세요.';
  return '돌보미 목록을 불러오지 못했습니다. 다시 조회해 주세요.';
}
export function matchErrorMessage(status, code) {
  if (status === 409 && Object.prototype.hasOwnProperty.call(matchMessages, code)) return matchMessages[code];
  if (status === 404) return '선택한 돌봄 수요 사본을 찾을 수 없습니다. 수요를 다시 선택해 주세요.';
  if (status === 403) return '이용자 권한과 필수 동의를 확인해 주세요.';
  if (status === 400) return '요청 정보를 확인해 주세요. 돌봄 수요와 돌보미를 다시 선택해 주세요.';
  return '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}
function localTime(value) {
  const time = value ? new Date(value).getTime() : NaN;
  return Number.isNaN(time) ? null : time;
}
/** Builds query parameters from non-empty filters; datetime-local values are local times converted to epoch milliseconds. */
export function searchParams(state) {
  const params = new URLSearchParams();
  for (const name of filterNames) {
    const value = (state[name] || '').trim();
    if (value) params.set(name, value);
  }
  const start = localTime(state.careStartAt);
  const end = localTime(state.careEndAt);
  if (start != null) params.set('careStartAt', String(start));
  if (end != null) params.set('careEndAt', String(end));
  if (state.declaredAvailable) params.set('declaredAvailable', 'true');
  if (state.favoriteOnly) params.set('favoriteOnly', 'true');
  if (state.demandSnapshotId) params.set('demandSnapshotId', state.demandSnapshotId);
  const sort = state.sorting[0];
  params.set('sort', `${sort.id},${sort.desc ? 'desc' : 'asc'}`);
  params.set('page', String(state.pageIndex));
  params.set('size', String(state.pageSize));
  return params;
}

/** Sort keys and the paging state live in the TanStack core table; the cards are rendered from its row model. */
const columns = ['publishedAt', 'rating', 'hourlyRate', 'availability'].map(id => ({ id, accessorFn: row => row[id] }));
const resetNames = ['q', 'regionCode', 'careType', 'qualification', 'ageBand', 'maxHourlyRate', 'careStartAt', 'careEndAt'];

export function registerCaregiverSearch(doc, dialog) {
  const root = doc.querySelector('[data-caregiver-search]');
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
  const form = root.querySelector('[data-search-filters]');
  fillSelect(doc, form.elements.regionCode, 'region', '전체');
  fillSelect(doc, form.elements.careType, 'careType', '전체');
  fillSelect(doc, form.elements.ageBand, 'ageBand', '전체');
  const list = root.querySelector('[data-caregiver-cards]');
  const sortSelect = form.elements.sortKey;
  const previous = root.querySelector('[data-table-prev]');
  const next = root.querySelector('[data-table-next]');
  const pageLabel = root.querySelector('[data-table-page]');
  const basis = root.querySelector('[data-sort-basis]');
  const slotStatus = root.querySelector('[data-slot-status]');
  const feedback = root.querySelector('[data-feedback]');
  const detail = root.querySelector('[data-detail]');
  const detailTitle = root.querySelector('[data-detail-title]');
  const detailStatus = root.querySelector('[data-detail-status]');
  const detailList = root.querySelector('[data-detail-list]');
  const detailActions = root.querySelector('[data-detail-actions]');
  // The dialog lives directly under body so the whole page can be made inert while it is open.
  doc.body?.append(detail);
  const snapshotSelect = form.elements.demandSnapshotId;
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
  let hasPeriod = false;
  let detailLoading = null;
  let returnId = null;
  const shell = createModalDialog(doc, detail, { title: detailTitle, onEscape: () => closeDetail() });
  const favorites = new Map();
  let sortable = ['publishedAt', 'availability'];
  const labels = new Map();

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
  let state = { ...table.initialState, sorting: sortingFromSelect(),
    pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } };
  table.setOptions(options => ({ ...options, state }));

  function sortingFromSelect() {
    const [id, direction] = (sortSelect.value || 'publishedAt,desc').split(',');
    return [{ id, desc: direction === 'desc' }];
  }
  function hasSchedule() {
    return Boolean(snapshotSelect.value || (form.elements.careStartAt.value && form.elements.careEndAt.value));
  }
  /** Sort options the current response or inputs cannot serve are disabled. */
  function syncSortOptions() {
    for (const option of sortSelect.options) {
      const key = option.value.split(',')[0];
      option.disabled = !sortable.includes(key) || (key === 'availability' && !hasSchedule());
    }
  }
  function resetFilters() {
    for (const name of resetNames) form.elements[name].value = '';
    form.elements.declaredAvailable.checked = false;
    form.elements.favoriteOnly.checked = false;
    applyFilters();
  }
  function readFilters() {
    const values = {};
    for (const name of [...filterNames, 'careStartAt', 'careEndAt']) {
      const control = form.elements[name];
      values[name] = control.disabled ? '' : control.value;
    }
    values.declaredAvailable = form.elements.declaredAvailable.checked;
    values.favoriteOnly = form.elements.favoriteOnly.checked;
    values.demandSnapshotId = snapshotSelect.value;
    return values;
  }
  function say(message) {
    feedback.textContent = message;
    if (shell.isOpen()) detailStatus.textContent = message;
    else feedback.focus();
  }
  /** Only the clicked 프로필 보기 button shows the loading state; the other cards stay usable. */
  function markDetailBusy() {
    for (const button of list.querySelectorAll('button')) {
      if (button.dataset.action !== 'detail') continue;
      const on = detailLoading !== null && button.dataset.id === detailLoading;
      button.setAttribute('aria-busy', String(on));
      button.textContent = on ? '불러오는 중' : '프로필 보기';
    }
  }
  function detailButton(id) {
    return [...list.querySelectorAll('button')].find(button => button.dataset.action === 'detail' && button.dataset.id === id);
  }
  function selectedSnapshotLabel() {
    return snapshotSelect.selectedOptions[0]?.textContent || '';
  }
  function favoriteButton(id, size) {
    const on = favorites.get(id) === true;
    const label = labels.get(id) || '돌보미';
    const button = doc.createElement('button');
    button.type = 'button';
    button.className = `krds-btn ${size} ${on ? 'primary' : 'secondary'}`;
    button.dataset.action = 'favorite';
    button.dataset.id = id;
    button.setAttribute('aria-pressed', String(on));
    const text = on ? '관심 해제' : '관심 등록';
    // The accessible name starts with the visible text (WCAG 2.5.3) and adds which caregiver (display label) it acts on.
    button.setAttribute('aria-label', `${text}: ${label}`);
    button.textContent = text;
    button.disabled = busy;
    return button;
  }
  function messageItem() {
    const item = doc.createElement('li');
    item.className = 'caregiver-cards-message';
    const text = doc.createElement('p');
    item.append(text);
    if (loading) {
      text.textContent = '조회 중입니다.';
      return item;
    }
    const button = doc.createElement('button');
    button.type = 'button';
    button.className = 'krds-btn medium secondary';
    if (failed) {
      text.textContent = '목록을 불러오지 못했습니다.';
      button.textContent = '다시 조회';
      button.dataset.tableRetry = '';
    } else {
      text.textContent = '조건에 맞는 돌보미가 없습니다.';
      button.textContent = '조건 초기화';
      button.dataset.resetFilters = '';
    }
    item.append(button);
    return item;
  }
  function render() {
    syncSortOptions();
    for (const old of [...detailActions.querySelectorAll('button')]) {
      if (old.dataset.action === 'favorite') old.replaceWith(favoriteButton(old.dataset.id, 'medium'));
      else old.disabled = busy;
    }
    list.replaceChildren();
    const rows = table.getRowModel().rows;
    for (const row of rows) labels.set(row.original.caregiverId, row.original.displayLabel || '돌보미');
    for (const row of rows) list.append(buildCard(doc, row.original, { busy, favoriteButton }));
    if (!rows.length) list.append(messageItem());
    markDetailBusy();
    list.setAttribute('aria-busy', String(loading));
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
  function applyResponseMeta(result) {
    const filterable = Array.isArray(result.filterableFields) ? result.filterableFields : [];
    for (const name of ['regionCode', 'careType', 'qualification', 'ageBand', 'maxHourlyRate']) {
      const control = form.elements[name];
      control.disabled = !filterable.includes(name);
      control.title = control.disabled ? '현재 공개 범위에 없는 항목이라 조건으로 사용할 수 없습니다.' : '';
    }
    sortable = Array.isArray(result.sortableFields) ? result.sortableFields : ['publishedAt'];
    hasPeriod = Boolean(result.period);
    const sort = result.sortBasis;
    basis.textContent = sort && typeof sort.description === 'string' ? `정렬 기준: ${sort.description}` : '';
    const slots = result.demandSlots;
    slotStatus.textContent = slots
      ? `선택한 수요의 잔여 요청 슬롯: ${slots.remainingSlots} / ${slots.max} (요청 중인 돌보미 ${slots.activeCount}명${slots.alreadyConfirmed ? ' · 이미 확정됨' : ''})`
      : '돌봄 수요 사본을 선택하면 잔여 요청 슬롯을 표시합니다.';
  }
  async function load() {
    if (!active) return false;
    invalidate();
    const current = sequence;
    controller = new AbortController();
    const params = searchParams({ ...filters, sorting: state.sorting, ...state.pagination });
    try {
      const response = await fetch(`${root.dataset.apiUrl}?${params}`, {
        headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: controller.signal,
      });
      if (!active || sequence !== current) return false;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        throw Object.assign(new Error('LOGIN'), { status: 401 });
      }
      if (!response.ok) {
        const problem = await response.json().catch(() => ({}));
        throw Object.assign(new Error('HTTP'), { status: response.status, code: problem.code });
      }
      const result = await response.json();
      if (!active || sequence !== current) return false;
      if (!Array.isArray(result.items) || !Number.isSafeInteger(result.total) || result.total < 0
          || result.page !== state.pagination.pageIndex || result.size !== state.pagination.pageSize
          || result.items.some(item => !item || typeof item.caregiverId !== 'string' || typeof item.fields !== 'object')) {
        throw new Error('RESPONSE');
      }
      const lastPage = Math.max(0, Math.ceil(result.total / state.pagination.pageSize) - 1);
      if (state.pagination.pageIndex > lastPage) {
        table.setPageIndex(lastPage);
        return false;
      }
      applyResponseMeta(result);
      for (const item of result.items) favorites.set(item.caregiverId, item.favorite === true);
      table.setOptions(options => ({ ...options, data: result.items, rowCount: result.total }));
      status.textContent = result.total ? `조회 결과 ${result.total.toLocaleString('ko-KR')}명입니다.` : '조건에 맞는 승인 돌보미가 없습니다.';
      return true;
    } catch (error) {
      if (!active || sequence !== current || error.name === 'AbortError') return false;
      failed = true;
      status.textContent = error.status === 401 ? '다시 로그인해 주세요.' : errorMessage(error.status, error.code);
      return false;
    } finally {
      if (active && sequence === current) {
        loading = false;
        render();
      }
    }
  }
  function validPeriod() {
    const start = form.elements.careStartAt;
    const end = form.elements.careEndAt;
    const from = localTime(start.value);
    const to = localTime(end.value);
    end.setCustomValidity(from == null !== (to == null) ? '돌봄 시작과 종료를 함께 입력해 주세요.'
      : from != null && to <= from ? '종료는 시작보다 늦어야 합니다.' : '');
    return form.reportValidity();
  }
  function applyFilters() {
    clearTimeout(debounce);
    if (!validPeriod()) return;
    filters = readFilters();
    // A sort that needs a care period falls back to the default once the period is gone.
    if (!hasSchedule() && sortSelect.value.startsWith('availability')) sortSelect.value = 'publishedAt,desc';
    table.setState(old => ({ ...old, sorting: sortingFromSelect(), pagination: { pageIndex: 0, pageSize: Number(form.elements.size.value) } }));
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
      detailActions.replaceChildren();
      detailStatus.textContent = `${labels.get(id) || '돌보미'} 공개 프로필`;
      const entries = Object.entries(profile.fields || {});
      for (const [key, value] of entries.length ? entries : [['', null]]) {
        const term = doc.createElement('dt');
        const description = doc.createElement('dd');
        term.textContent = key ? fieldLabels[key] || key : '공개된 항목';
        description.textContent = key ? fieldText(key, value) : '공개 범위로 허용된 항목이 없습니다.';
        detailList.append(term, description);
      }
      const ratingTerm = doc.createElement('dt');
      const ratingValue = doc.createElement('dd');
      ratingTerm.textContent = '평균 만족도';
      ratingValue.textContent = satisfactionText(profile.satisfaction);
      detailList.append(ratingTerm, ratingValue);
      const request = doc.createElement('button');
      request.type = 'button';
      request.className = 'krds-btn medium primary';
      request.dataset.action = 'request';
      request.dataset.id = id;
      request.textContent = '이 돌보미에게 매칭 요청';
      request.disabled = busy;
      detailActions.append(request, favoriteButton(id, 'medium'));
      detailTitle.textContent = `${labels.get(id) || '돌보미'} 상세`;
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
    detailActions.replaceChildren();
    detailStatus.textContent = '';
    markDetailBusy();
    const target = returnId && detailButton(returnId);
    returnId = null;
    if (target?.isConnected) target.focus();
  }

  async function toggleFavorite(id, origin) {
    if (!active || busy || loading) return;
    const on = favorites.get(id) !== true;
    busy = true;
    render();
    writeController = new AbortController();
    try {
      await setFavorite(doc, root.dataset.favoritesUrl, id, on, writeController.signal);
      favorites.set(id, on);
      await load();
      if (active) say(on ? `${labels.get(id) || '돌보미'}을(를) 관심 돌보미로 저장했습니다.` : `${labels.get(id) || '돌보미'}을(를) 관심 돌보미에서 해제했습니다.`);
    } catch (error) {
      if (!active || error.name === 'AbortError') return;
      if (error.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      await load();
      if (active) say(writeErrorMessage(error.status, error.code));
    } finally {
      if (active) {
        busy = false;
        render();
        const again = [...(shell.isOpen() ? detail : root).querySelectorAll('button')].find(button => button.dataset.action === 'favorite' && button.dataset.id === id);
        (again || origin)?.focus();
      }
    }
  }

  async function requestMatch(id, origin) {
    if (!active || busy || loading) return;
    if (!snapshotSelect.value) {
      say('먼저 신청할 돌봄 수요 사본을 선택해 주세요.');
      snapshotSelect.focus();
      return;
    }
    const token = doc.querySelector('meta[name="csrf-token"]')?.content;
    const header = doc.querySelector('meta[name="csrf-header"]')?.content;
    if (!token || !header) {
      say('보안 정보를 확인할 수 없습니다. 화면을 다시 불러와 주세요.');
      return;
    }
    busy = true;
    render();
    let sent = false;
    try {
      const decision = await dialog.fire({
        title: '이 돌보미에게 매칭을 요청할까요?', text: `${labels.get(id) || '돌보미'} · ${selectedSnapshotLabel()}`, showCancelButton: true, cancelButtonText: '돌아가기',
      });
      if (!active || decision.isConfirmed !== true) return;
      sent = true;
      writeController = new AbortController();
      const response = await fetch(root.dataset.matchUrl, {
        method: 'POST', credentials: 'same-origin', signal: writeController.signal,
        headers: { Accept: 'application/json', 'Content-Type': 'application/json', [header]: token },
        body: JSON.stringify({ demandSnapshotId: snapshotSelect.value, caregiverId: id }),
      });
      if (!active) return;
      if (response.status === 401) {
        view.location.assign(root.dataset.loginUrl);
        return;
      }
      if (!response.ok) {
        const problem = await response.json().catch(() => ({}));
        throw Object.assign(new Error('HTTP'), { status: response.status, code: problem.code });
      }
      const created = await response.json();
      closeDetail();
      await load();
      if (active) say(`${labels.get(id) || '돌보미'}에게 매칭을 요청했습니다.${Number.isInteger(created.remainingSlots) ? ` 남은 요청 슬롯은 ${created.remainingSlots}개입니다.` : ''}`);
    } catch (error) {
      if (!active || error.name === 'AbortError') return;
      if (sent) {
        await load();
        if (active) say(matchErrorMessage(error.status, error.code));
      } else say('확인 창을 열지 못했습니다. 화면을 다시 불러와 주세요.');
    } finally {
      if (active) {
        busy = false;
        render();
        if (!sent && origin?.isConnected) origin.focus();
      }
    }
  }

  async function loadSnapshots() {
    try {
      const response = await fetch(root.dataset.demandsUrl, { headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: snapshotLoad.signal });
      if (!response.ok) throw new Error('DEMANDS');
      const demands = (await response.json()).filter(demand => demand.writeStatus === 'COMPLETE').slice(0, 20);
      const latest = await Promise.all(demands.map(async demand => {
        const result = await fetch(`${root.dataset.demandsUrl}/${encodeURIComponent(demand.demandId)}/snapshots?size=1`,
          { headers: { Accept: 'application/json' }, credentials: 'same-origin', cache: 'no-store', signal: snapshotLoad.signal });
        if (!result.ok) return null;
        return (await result.json()).items?.[0] || null;
      }));
      if (!active) return;
      for (const snapshot of latest.filter(Boolean)) {
        const option = doc.createElement('option');
        option.value = snapshot.demandSnapshotId;
        option.textContent = `${snapshot.careType ? codeLabel('careType', snapshot.careType) : '돌봄'} · ${formatTime(snapshot.careStartAt)} ~ ${formatTime(snapshot.careEndAt)} (사본 ${snapshot.snapshotNo})`;
        snapshotSelect.append(option);
      }
    } catch (error) {
      if (active && error.name !== 'AbortError') slotStatus.textContent = '돌봄 수요 사본을 불러오지 못했습니다. 매칭 요청 전에 화면을 다시 불러와 주세요.';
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
    if (event.target.name === 'sortKey') table.setSorting(sortingFromSelect());
    else if (!debounced.has(event.target.name)) applyFilters();
  }
  function click(event) {
    if (event.target.closest('[data-reset-filters]')) resetFilters();
    if (event.target.closest('[data-table-prev]')) table.previousPage();
    if (event.target.closest('[data-table-next]')) table.nextPage();
    if (event.target.closest('[data-table-retry]')) applyFilters();
    if (event.target.closest('[data-detail-close]')) closeDetail();
    const action = event.target.closest('button[data-action]');
    if (action && !action.disabled) {
      if (action.dataset.action === 'detail') showDetail(action.dataset.id);
      else if (action.dataset.action === 'favorite') toggleFavorite(action.dataset.id, action);
      else requestMatch(action.dataset.id, action);
    }
  }

  const snapshotLoad = new AbortController();
  form.addEventListener('submit', submit);
  form.addEventListener('input', input);
  form.addEventListener('change', change);
  root.addEventListener('click', click);
  detail.addEventListener('click', click);
  root.querySelector('[data-table-search]').disabled = false;
  retry.disabled = false;
  loadSnapshots();
  applyFilters();

  return function cleanup() {
    if (!active) return;
    active = false;
    sequence += 1;
    controller?.abort();
    detailController?.abort();
    writeController?.abort();
    snapshotLoad.abort();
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
