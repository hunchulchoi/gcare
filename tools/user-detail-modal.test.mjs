import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

// User-side detail screens open their detail in a KRDS modal instead of an area below the list.
// The shared DOM stub has no replaceWith; the caregiver page swaps the favorite toggle in place.
El.prototype.replaceWith ??= function replaceWith(node) { const p = this.parent; p.children[p.children.indexOf(this)] = node; node.parent = p; this.parent = null; };
const read = name => readFileSync(new URL(`../src/main/webapp/WEB-INF/templates/${name}.html`, import.meta.url), 'utf8');
const json = (value, status = 200) => ({ ok: status < 400, status, json: async () => value });
const isOpen = modal => modal.classList.has('shown') && modal.classList.has('in');
const make = (d, tag, attrs, parent) => d.el(tag, attrs, parent);

/** Builds the modal skeleton every screen shares; `prefix` is the data attribute of the dialog itself. */
function buildModal(d, parent, hook, parts) {
  const modal = make(d, 'section', { [hook]: '', role: 'dialog' }, parent);
  const title = make(d, 'h2', { [parts.title]: '', tabindex: '-1' }, modal);
  const nodes = { modal, title };
  for (const [key, attr, tag = 'div'] of parts.others) nodes[key] = make(d, tag, { [attr]: '' }, modal);
  nodes.cancel = make(d, 'button', { [parts.close]: '' }, modal);
  nodes.close = make(d, 'button', { [parts.close]: '' }, modal);
  make(d, 'div', { class: 'modal-back' }, modal).classList.add('modal-back');
  return nodes;
}

async function withGlobals(d, fetcher, work) {
  const old = [globalThis.fetch, globalThis.window];
  globalThis.fetch = fetcher; globalThis.window = d.defaultView;
  try { await work(); } finally { [globalThis.fetch, globalThis.window] = old; }
}

// ---------------------------------------------------------------- templates
for (const [name, hook, labelledby] of [
  ['caregiver-search', 'data-detail', 'cs-detail-title'],
  ['favorite-caregivers', 'data-detail', 'fav-detail-title'],
  ['voucher-claims', 'data-claim-detail', 'claim-detail-title'],
  ['care-demand-snapshots', 'data-snapshot-detail', 'snapshot-detail-heading'],
]) {
  test(`${name}: the detail is a KRDS modal dialog and no inline detail area is left`, () => {
    const html = read(name);
    const tag = new RegExp(`<section\\b[^>]*\\b${hook}\\b[^>]*>`).exec(html)?.[0] ?? '';
    assert.match(tag, /class="krds-modal record-modal"/);
    assert.match(tag, /role="dialog"/);
    assert.match(tag, /aria-modal="true"/);
    assert.ok(tag.includes(`aria-labelledby="${labelledby}"`), `labelled by ${labelledby}`);
    assert.doesNotMatch(tag, /consent-notice|snapshot-detail-section|\bhidden\b/);
    assert.match(html, new RegExp(`id="${labelledby}"[^>]*>|<h2[^>]*id="${labelledby}"`));
    assert.match(html, /class="modal-title"|modal-title/);
    assert.match(html, /<div class="modal-back"><\/div>/);
    assert.match(html, /class="krds-btn medium icon btn-close"[^>]*><span class="sr-only">닫기<\/span><i class="svg-icon ico-popup-close" aria-hidden="true"><\/i>/);
    assert.match(html, /class="modal-btn btn-wrap"/);
    assert.doesNotMatch(html, /style="/);
  });
}

// ---------------------------------------------------------------- 돌보미 찾기
const SEARCH_ITEMS = ['cg-1', 'cg-2'].map((id, i) => ({ caregiverId: id, displayLabel: `김${i}○ 돌보미`, publishedAt: i, fields: { regionCodes: ['SEOUL-GN'] },
  approval: { validUntil: null }, availability: 'NOT_REQUESTED', favorite: false, satisfaction: { average: null, count: 0, insufficient: true } }));

function searchHarness() {
  const d = fakeDocument();
  const root = make(d, 'section', { 'data-caregiver-search': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/caregivers', profileUrl: '/api/caregivers', matchUrl: '/api/match-requests', demandsUrl: '/api/care-demands', favoritesUrl: '/api/user/favorite-caregivers', loginUrl: '/login' });
  const form = make(d, 'form', { 'data-search-filters': '' }, root);
  const control = (value = '') => Object.assign(new El(d, 'select'), { value, setCustomValidity() {}, options: [], selectedOptions: [] });
  const sortKey = control('publishedAt,desc');
  sortKey.options = ['publishedAt,desc', 'rating,desc'].map(value => ({ value, disabled: false }));
  form.elements = { q: control(), regionCode: control(), careType: control(), qualification: control(), ageBand: control(), maxHourlyRate: control(),
    careStartAt: control(), careEndAt: control(), demandSnapshotId: control(), size: control('12'), sortKey,
    declaredAvailable: { checked: false }, favoriteOnly: { checked: false } };
  for (const hook of ['data-table-status', 'data-table-retry', 'data-table-prev', 'data-table-next', 'data-table-page', 'data-sort-basis', 'data-slot-status', 'data-table-search']) make(d, 'span', { [hook]: '' }, root);
  const feedback = make(d, 'p', { 'data-feedback': '', tabindex: '-1' }, root);
  const list = make(d, 'ul', { 'data-caregiver-cards': '' }, root);
  const m = buildModal(d, root, 'data-detail', { title: 'data-detail-title', close: 'data-detail-close',
    others: [['status', 'data-detail-status', 'p'], ['list', 'data-detail-list', 'dl'], ['actions', 'data-detail-actions']] });
  const calls = [], fired = [], gates = {};
  const csrf = { content: 'tok' };
  d.querySelector = sel => sel === '[data-caregiver-search]' ? root : sel.includes('csrf') ? csrf : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push({ key, body: options.body && JSON.parse(options.body) });
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/care-demands') return json([]);
    if (key === 'GET /api/caregivers') return json({ items: SEARCH_ITEMS, total: 2, page: 0, size: 12, filterableFields: [], sortableFields: ['publishedAt'] });
    if (key === 'POST /api/match-requests') return json({ remainingSlots: 2 }, 201);
    if (key.startsWith('PUT') || key.startsWith('DELETE')) return json({});
    const id = url.split('/')[3];
    if (id === 'missing') return json({}, 404);
    return json({ fields: { regionCodes: ['SEOUL-GN'], selfIntroduction: '<b>안녕</b>' }, satisfaction: { average: 4.5, count: 6, insufficient: false } });
  };
  const swal = { fire: async o => { fired.push(o); return { isConfirmed: true }; } };
  const withApp = async work => withGlobals(d, fetcher, async () => {
    const { registerCaregiverSearch } = await import('../src/main/frontend/caregiver-search.js');
    const release = registerCaregiverSearch(d, swal); await ticks();
    try { await work(release); } finally { release(); }
  });
  const button = (id, action) => list.querySelectorAll('button').find(b => b.dataset.id === id && b.dataset.action === action);
  return { d, root, form, cards: list, feedback, ...m, calls, fired, gates, withApp, button };
}

test('caregiver-search: 프로필 보기 shows only the clicked button as loading, then opens the profile in a modal', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body, 'dialog under body');
    const gate = h.gates['GET /api/caregivers/cg-1/public-profile'] = deferred();
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    const loading = h.button('cg-1', 'detail');
    assert.equal(loading.getAttribute('aria-busy'), 'true');
    assert.match(loading.textContent, /불러오는 중/);
    assert.equal(h.button('cg-2', 'detail').disabled, false);
    assert.equal(h.button('cg-2', 'detail').textContent, '프로필 보기');
    assert.equal(isOpen(h.modal), false);
    gate.resolve(); await ticks();
    assert.equal(isOpen(h.modal), true);
    assert.ok(h.d.activeElement === h.title, 'focus');
    assert.ok(h.d.body.classList.has('record-modal-open'));
    assert.match(h.list.parent.textContent + h.modal.textContent, /<b>안녕<\/b>/, 'profile text stays text');
    assert.ok(h.modal.querySelectorAll('button').some(b => b.dataset.action === 'request'));
    assert.ok(h.modal.querySelectorAll('button').some(b => b.dataset.action === 'favorite'));
    assert.equal(h.button('cg-1', 'detail').getAttribute('aria-busy'), 'false');
    assert.equal(h.button('cg-1', 'detail').textContent, '프로필 보기');
  });
});

test('caregiver-search: Esc and the close buttons return focus to the clicked button', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    for (const closer of [() => h.modal.dispatch('keydown', { key: 'Escape' }), () => h.close.dispatch('click'), () => h.cancel.dispatch('click')]) {
      h.button('cg-2', 'detail').dispatch('click'); await ticks();
      assert.equal(isOpen(h.modal), true);
      closer(); await ticks();
      assert.equal(isOpen(h.modal), false);
      assert.equal(h.d.body.classList.has('record-modal-open'), false);
      assert.ok(h.d.activeElement === h.button('cg-2', 'detail'), 'focus');
    }
  });
});

test('caregiver-search: a late profile response of an earlier click cannot replace the latest one', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    const first = h.gates['GET /api/caregivers/cg-1/public-profile'] = deferred();
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    h.button('cg-2', 'detail').dispatch('click'); await ticks();
    assert.equal(isOpen(h.modal), true);
    first.resolve(); await ticks();
    assert.ok(h.modal.querySelectorAll('button').filter(b => b.dataset.action === 'request').every(b => b.dataset.id === 'cg-2'));
  });
});

test('caregiver-search: a failed profile keeps the page usable and reports inline and with SweetAlert2', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    h.cards.querySelectorAll('button').find(b => b.dataset.action === 'detail').dataset.id = 'missing';
    h.button('missing', 'detail').dispatch('click'); await ticks();
    assert.equal(isOpen(h.modal), false);
    assert.match(h.feedback.textContent, /프로필/);
    assert.equal(h.fired.length, 1);
    assert.equal(h.fired[0].icon, 'error');
    assert.equal(h.button('missing', 'detail').getAttribute('aria-busy'), 'false');
    assert.equal(h.button('missing', 'detail').disabled, false);
  });
});

test('caregiver-search: 매칭 요청 inside the modal confirms with SweetAlert2 and posts the same request, then closes the modal', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    h.form.elements.demandSnapshotId.value = 'snap-1';
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    const request = h.modal.querySelectorAll('button').find(b => b.dataset.action === 'request');
    request.dispatch('click'); await ticks(12);
    assert.equal(h.fired.length, 1);
    const post = h.calls.find(c => c.key === 'POST /api/match-requests');
    assert.deepEqual(post.body, { demandSnapshotId: 'snap-1', caregiverId: 'cg-1' });
    assert.equal(isOpen(h.modal), false);
    assert.match(h.feedback.textContent, /매칭을 요청했습니다/);
  });
});

test('caregiver-search: 관심 등록 inside the modal calls the favorite endpoint and keeps the modal open', async () => {
  const h = searchHarness(); await h.withApp(async () => {
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    h.modal.querySelectorAll('button').find(b => b.dataset.action === 'favorite').dispatch('click'); await ticks(12);
    assert.ok(h.calls.some(c => c.key === 'PUT /api/user/favorite-caregivers/cg-1'));
    assert.equal(isOpen(h.modal), true);
  });
});

test('caregiver-search: releasing the page removes the dialog and the page lock', async () => {
  const h = searchHarness(); let release;
  await h.withApp(async r => { release = r; h.button('cg-1', 'detail').dispatch('click'); await ticks(); assert.equal(isOpen(h.modal), true); });
  assert.ok(h.modal.parent === null, 'dialog removed');
  assert.equal(h.d.body.classList.has('record-modal-open'), false);
});

// ---------------------------------------------------------------- 관심 돌보미
function favoriteHarness() {
  const d = fakeDocument();
  const root = make(d, 'section', { 'data-favorite-caregivers': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/user/favorite-caregivers', profileUrl: '/api/caregivers', loginUrl: '/login' });
  const form = make(d, 'form', { 'data-table-filters': '' }, root);
  const control = value => Object.assign(new El(d, 'select'), { value });
  form.elements = { q: control(''), status: control(''), size: control('20') };
  for (const hook of ['data-table-status', 'data-table-retry', 'data-table-prev', 'data-table-next', 'data-table-page', 'data-table-search']) make(d, 'span', { [hook]: '' }, root);
  const feedback = make(d, 'p', { 'data-feedback': '', tabindex: '-1' }, root);
  const table = make(d, 'table', { 'data-favorite-table': '' }, root);
  make(d, 'thead', {}, table);
  const body = make(d, 'tbody', {}, table);
  const m = buildModal(d, root, 'data-detail', { title: 'data-detail-title', close: 'data-detail-close',
    others: [['status', 'data-detail-status', 'p'], ['list', 'data-detail-list', 'dl']] });
  const gates = {}, calls = [];
  d.querySelector = sel => sel === '[data-favorite-caregivers]' ? root : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const fetcher = async url => {
    const key = 'GET ' + url.split('?')[0]; calls.push(key);
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/user/favorite-caregivers') {
      return json({ items: ['cg-1', 'cg-2'].map((id, i) => ({ caregiverId: id, status: 'AVAILABLE', fields: {}, approval: { validUntil: null }, satisfaction: { average: null, count: 0, insufficient: true }, createdAt: i })), total: 2, page: 0, size: 20, limit: 100 });
    }
    if (url.includes('cg-404')) return json({}, 404);
    return json({ fields: { regionCodes: ['서울'], selfIntroduction: '<i>소개</i>' } });
  };
  const fired = [];
  const withApp = async work => withGlobals(d, fetcher, async () => {
    const { registerFavoriteCaregivers } = await import('../src/main/frontend/favorite-caregivers.js');
    const release = registerFavoriteCaregivers(d, { fire: async o => { fired.push(o); return { isConfirmed: true }; } }); await ticks();
    try { await work(); } finally { release(); }
  });
  const button = (id, action) => body.querySelectorAll('button').find(b => b.dataset.id === id && b.dataset.action === action);
  return { d, root, feedback, body, ...m, gates, calls, fired, withApp, button };
}

test('favorite-caregivers: 상세 shows only the clicked button as loading, then opens the profile in a modal', async () => {
  const h = favoriteHarness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body, 'dialog under body');
    const gate = h.gates['GET /api/caregivers/cg-1/public-profile'] = deferred();
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    assert.equal(h.button('cg-1', 'detail').getAttribute('aria-busy'), 'true');
    assert.match(h.button('cg-1', 'detail').textContent, /불러오는 중/);
    assert.equal(h.button('cg-2', 'detail').disabled, false);
    assert.equal(h.button('cg-1', 'remove').disabled, false);
    assert.equal(isOpen(h.modal), false);
    gate.resolve(); await ticks();
    assert.equal(isOpen(h.modal), true);
    assert.ok(h.d.activeElement === h.title, 'focus');
    assert.match(h.modal.textContent, /<i>소개<\/i>/);
    assert.equal(h.button('cg-1', 'detail').textContent, '상세');
    assert.equal(h.button('cg-1', 'detail').getAttribute('aria-busy'), 'false');
  });
});

test('favorite-caregivers: Esc and close buttons return focus to the clicked button', async () => {
  const h = favoriteHarness(); await h.withApp(async () => {
    for (const closer of [() => h.modal.dispatch('keydown', { key: 'Escape' }), () => h.close.dispatch('click'), () => h.cancel.dispatch('click')]) {
      h.button('cg-2', 'detail').dispatch('click'); await ticks();
      closer(); await ticks();
      assert.equal(isOpen(h.modal), false);
      assert.ok(h.d.activeElement === h.button('cg-2', 'detail'), 'focus');
    }
  });
});

test('favorite-caregivers: a failed profile stays inline and in SweetAlert2 without opening the modal', async () => {
  const h = favoriteHarness(); await h.withApp(async () => {
    h.body.querySelectorAll('button').find(b => b.dataset.action === 'detail').dataset.id = 'cg-404';
    h.button('cg-404', 'detail').dispatch('click'); await ticks();
    assert.equal(isOpen(h.modal), false);
    assert.match(h.feedback.textContent, /프로필/);
    assert.equal(h.fired.length, 1);
    assert.equal(h.button('cg-404', 'detail').disabled, false);
  });
});

test('favorite-caregivers: late response of an earlier click is ignored', async () => {
  const h = favoriteHarness(); await h.withApp(async () => {
    const first = h.gates['GET /api/caregivers/cg-1/public-profile'] = deferred();
    h.button('cg-1', 'detail').dispatch('click'); await ticks();
    h.button('cg-2', 'detail').dispatch('click'); await ticks();
    first.resolve(); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(isOpen(h.modal), false);
    assert.ok(h.d.activeElement === h.button('cg-2', 'detail'), 'focus');
  });
});

// ---------------------------------------------------------------- 바우처 청구
const A = '11111111-1111-4111-8111-111111111111';
const B = '22222222-2222-4222-8222-222222222222';

function voucherHarness({ status = 'SUBMITTED' } = {}) {
  const d = fakeDocument();
  const root = make(d, 'section', { 'data-voucher-claims': '' }, d.body);
  Object.assign(root.dataset, { claimableUrl: '/api/user/voucher-claims/claimable', claimsUrl: '/api/user/voucher-claims', loginUrl: '/login' });
  const control = value => Object.assign(new El(d, 'input'), { value });
  const filters = make(d, 'form', { 'data-claim-filters': '' }, root);
  filters.elements = { q: control(''), sort: control('careEndAt,desc'), size: control('20') };
  for (const hook of ['data-claim-status', 'data-account-notice', 'data-claim-prev', 'data-claim-next', 'data-claim-page', 'data-claim-summary', 'data-claim-submit',
    'data-claim-select-page', 'data-claim-clear', 'data-claims-status', 'data-claims-prev', 'data-claims-next', 'data-claims-page']) make(d, 'span', { [hook]: '' }, root);
  const feedback = make(d, 'p', { 'data-claim-feedback': '', tabindex: '-1' }, root);
  const claimable = make(d, 'table', { 'data-claimable-table': '' }, root); make(d, 'tbody', {}, claimable);
  const claims = make(d, 'table', { 'data-claims-table': '' }, root);
  const claimsBody = make(d, 'tbody', {}, claims);
  const form = make(d, 'form', { 'data-claim-form': '' }, root);
  form.elements = { note: control(''), visibility: control('PUBLIC') };
  const m = buildModal(d, root, 'data-claim-detail', { title: 'data-claim-detail-title', close: 'data-claim-detail-close',
    others: [['feedback', 'data-claim-detail-feedback', 'p'], ['body', 'data-claim-detail-body']] });
  const gates = {}, calls = [], fired = [];
  const csrf = { content: 'tok' };
  d.querySelector = sel => sel === '[data-voucher-claims]' ? root : sel.includes('csrf') ? csrf : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  let state = status;
  const row = (id, i) => ({ claimId: id, submittedAt: 1700000000000 + i, itemCount: 1, totalAmount: 30000, status: id === A ? state : 'SUBMITTED' });
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key);
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/user/voucher-claims/claimable') return json({ items: [], total: 0, page: 0, size: 20, maxItemsPerClaim: 50, unitAmount: 30000, account: { ready: true } });
    if (key === 'GET /api/user/voucher-claims') return json({ items: [row(A, 0), row(B, 1)], total: 2, page: 0, size: 10 });
    if (key === `POST /api/user/voucher-claims/${A}/cancel`) { state = 'CANCELLED'; return json({ status: 'CANCELLED' }); }
    if (method === 'GET') {
      const id = url.split('/').pop();
      if (id === B) return json({}, 404);
      return json({ claimId: id, status: state, submittedAt: 1, totalAmount: 30000, itemCount: 1, categoryCode: 'support-a',
        items: [{ careStartAt: 1700000000000, careEndAt: 1700003600000, caregiverId: 'cg-1', lineAmount: 30000, amountVersion: 1 }] });
    }
    return json({}, 404);
  };
  const withApp = async work => withGlobals(d, fetcher, async () => {
    const { registerVoucherClaims } = await import('../src/main/frontend/voucher-claims.js');
    const dialog = { fire: async o => { fired.push(o); return { isConfirmed: true }; }, getPopup: () => null, close() {} };
    const release = registerVoucherClaims(d, { fire: dialog.fire, mixin: () => dialog }); await ticks();
    try { await work(); } finally { release(); }
  });
  const detailButton = id => claimsBody.querySelectorAll('button').find(b => b.dataset.claimId === id);
  return { d, root, pageFeedback: feedback, claimsBody, ...m, gates, calls, fired, withApp, detailButton };
}

test('voucher-claims: 명세 보기 shows only the clicked button as loading, then opens the claim in a modal', async () => {
  const h = voucherHarness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body, 'dialog under body');
    const gate = h.gates[`GET /api/user/voucher-claims/${A}`] = deferred();
    h.detailButton(A).dispatch('click'); await ticks();
    assert.equal(h.detailButton(A).getAttribute('aria-busy'), 'true');
    assert.match(h.detailButton(A).textContent, /불러오는 중/);
    assert.equal(h.detailButton(B).disabled, false);
    assert.equal(h.detailButton(B).textContent, '명세 보기');
    assert.equal(isOpen(h.modal), false);
    gate.resolve(); await ticks();
    assert.equal(isOpen(h.modal), true);
    assert.ok(h.d.activeElement === h.title, 'focus');
    assert.match(h.body.textContent, /청구 합계 30,000원/);
    assert.ok(h.body.querySelectorAll('button').some(b => b.dataset.claimCancelId === A), 'cancel stays available for a SUBMITTED claim');
    assert.equal(h.detailButton(A).getAttribute('aria-busy'), 'false');
    assert.equal(h.detailButton(A).textContent, '명세 보기');
  });
});

test('voucher-claims: Esc and close buttons return focus to the clicked 명세 보기 button', async () => {
  const h = voucherHarness(); await h.withApp(async () => {
    for (const closer of [() => h.modal.dispatch('keydown', { key: 'Escape' }), () => h.close.dispatch('click'), () => h.cancel.dispatch('click')]) {
      h.detailButton(A).dispatch('click'); await ticks();
      closer(); await ticks();
      assert.equal(isOpen(h.modal), false);
      assert.equal(h.d.body.classList.has('record-modal-open'), false);
      assert.ok(h.d.activeElement === h.detailButton(A), 'focus');
    }
  });
});

test('voucher-claims: cancelling inside the modal uses the same endpoint, confirms first and refreshes the detail in place', async () => {
  const h = voucherHarness(); await h.withApp(async () => {
    h.detailButton(A).dispatch('click'); await ticks();
    h.body.querySelectorAll('button').find(b => b.dataset.claimCancelId === A).dispatch('click'); await ticks(16);
    assert.equal(h.fired.length, 1);
    assert.ok(h.calls.includes(`POST /api/user/voucher-claims/${A}/cancel`));
    assert.equal(isOpen(h.modal), true);
    assert.match(h.body.textContent, /취소됨/);
    assert.equal(h.body.querySelectorAll('button').some(b => b.dataset.claimCancelId === A), false);
    assert.match(h.feedback.textContent, /청구를 취소했습니다/);
  });
});

test('voucher-claims: a failed detail stays inline and in SweetAlert2 without opening the modal', async () => {
  const h = voucherHarness(); await h.withApp(async () => {
    h.detailButton(B).dispatch('click'); await ticks();
    assert.equal(isOpen(h.modal), false);
    assert.match(h.pageFeedback.textContent, /명세/);
    assert.equal(h.fired.length, 1);
    assert.equal(h.detailButton(B).disabled, false);
    assert.equal(h.detailButton(B).getAttribute('aria-busy'), 'false');
  });
});

// ---------------------------------------------------------------- 사본 이력
const S1 = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1';
const S2 = 'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2';

function snapshotHarness() {
  const d = fakeDocument();
  d.querySelectorAll = () => [];
  const root = make(d, 'section', { 'data-demand-snapshots': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/care-demands/d1/snapshots', loginUrl: '/login' });
  const form = make(d, 'form', { 'data-table-filters': '' }, root);
  const control = value => Object.assign(new El(d, 'input'), { value, setCustomValidity() {} });
  form.elements = { q: control(''), capturedFrom: control(''), capturedTo: control(''), size: control('20') };
  for (const hook of ['data-table-status', 'data-table-retry', 'data-table-prev', 'data-table-next', 'data-table-page', 'data-table-search']) make(d, 'span', { [hook]: '' }, root);
  const table = make(d, 'table', { 'data-snapshots-table': '' }, root);
  make(d, 'thead', {}, table);
  const body = make(d, 'tbody', {}, table);
  const modal = make(d, 'section', { 'data-snapshot-detail': '', role: 'dialog' }, root);
  const title = make(d, 'h2', { 'data-detail-heading': '', tabindex: '-1' }, modal);
  make(d, 'span', { 'data-field': 'snapshotNo' }, title);
  make(d, 'span', { 'data-field': 'careType' }, modal);
  const children = make(d, 'table', { 'data-snapshot-children': '' }, modal);
  make(d, 'tbody', {}, children);
  const cancel = make(d, 'button', { 'data-detail-close': '' }, modal);
  const close = make(d, 'button', { 'data-detail-close': '' }, modal);
  make(d, 'div', { class: 'modal-back' }, modal).classList.add('modal-back');
  const gates = {}, fired = [];
  d.querySelector = sel => sel === '[data-demand-snapshots]' ? root : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const fetcher = async url => {
    const key = url.split('?')[0];
    if (gates[key]) await gates[key].promise;
    if (key === '/api/care-demands/d1/snapshots') {
      return json({ items: [S1, S2].map((id, i) => ({ demandSnapshotId: id, snapshotNo: i + 1, capturedAt: 1700000000000, careType: 'HOURLY', childCount: 1 })), total: 2, page: 0, size: 20 });
    }
    if (key.endsWith(S2)) return json({}, 404);
    const id = key.split('/').pop();
    return json({ demandSnapshotId: id, snapshotNo: 1, careType: 'HOURLY', children: [{ gender: 'M', relation: '자녀', birthYearMonth: '2020-01' }] });
  };
  const withApp = async work => withGlobals(d, fetcher, async () => {
    const { registerDemandSnapshots } = await import('../src/main/frontend/care-demand-snapshots.js');
    const release = registerDemandSnapshots(d, { fire: async o => { fired.push(o); return { isConfirmed: true }; } }); await ticks();
    try { await work(); } finally { release(); }
  });
  const button = id => body.querySelectorAll('button').find(b => b.dataset.snapshotRow === id);
  return { d, status: root.querySelector('[data-table-status]'), modal, title, cancel, close, children, gates, fired, withApp, button };
}

test('care-demand-snapshots: 사본 상세 shows only the clicked button as loading, then opens the detail in a modal', async () => {
  const h = snapshotHarness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body, 'dialog under body');
    const gate = h.gates[`/api/care-demands/d1/snapshots/${S1}`] = deferred();
    h.button(S1).dispatch('click'); await ticks();
    assert.equal(h.button(S1).getAttribute('aria-busy'), 'true');
    assert.match(h.button(S1).textContent, /불러오는 중/);
    assert.equal(h.button(S2).disabled, false);
    assert.equal(h.button(S2).textContent, '사본 상세');
    assert.equal(isOpen(h.modal), false);
    gate.resolve(); await ticks();
    assert.equal(isOpen(h.modal), true);
    assert.ok(h.d.activeElement === h.title, 'focus');
    assert.equal(h.children.querySelectorAll('td').length, 4);
    assert.equal(h.button(S1).textContent, '사본 상세');
    assert.equal(h.button(S1).getAttribute('aria-busy'), null);
  });
});

test('care-demand-snapshots: Esc and close buttons return focus to the clicked button', async () => {
  const h = snapshotHarness(); await h.withApp(async () => {
    for (const closer of [() => h.modal.dispatch('keydown', { key: 'Escape' }), () => h.close.dispatch('click'), () => h.cancel.dispatch('click')]) {
      h.button(S1).dispatch('click'); await ticks();
      closer(); await ticks();
      assert.equal(isOpen(h.modal), false);
      assert.equal(h.d.body.classList.has('record-modal-open'), false);
      assert.ok(h.d.activeElement === h.button(S1), 'focus');
    }
  });
});

test('care-demand-snapshots: a failed detail keeps the modal closed and reports in SweetAlert2', async () => {
  const h = snapshotHarness(); await h.withApp(async () => {
    h.button(S2).dispatch('click'); await ticks();
    assert.equal(isOpen(h.modal), false);
    assert.equal(h.fired.length, 1);
    assert.equal(h.button(S2).disabled, false);
  });
});
