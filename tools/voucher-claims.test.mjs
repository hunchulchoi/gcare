import test from 'node:test';
import assert from 'node:assert/strict';
import { registerVoucherClaims } from '../src/main/frontend/voucher-claims.js';

// Recording DOM: handlers stay reachable so a test can fire them, and a leftover handler shows up as a leak after cleanup.
function dom() {
  const live = new Set();
  const ids = new WeakMap();
  let next = 0;
  const id = object => { if (!ids.has(object)) ids.set(object, ++next); return ids.get(object); };
  const make = (tag = 'div') => {
    const node = {
      tag, dataset: {}, children: [], textContent: '', value: '', disabled: false, hidden: false, checked: false, attrs: {}, handlers: {}, subs: new Map(),
      classList: { add() {}, remove() {} }, remove() {}, append(...items) { node.children.push(...items); }, replaceChildren(...items) { node.children = items; },
      setAttribute(name, value) { node.attrs[name] = value; }, removeAttribute() {},
      addEventListener(name, handler) { live.add(`${id(node)}:${name}:${id(handler)}`); node.handlers[name] = handler; },
      removeEventListener(name, handler) { live.delete(`${id(node)}:${name}:${id(handler)}`); delete node.handlers[name]; },
      querySelector: selector => { if (!node.subs.has(selector)) node.subs.set(selector, make()); return node.subs.get(selector); },
      querySelectorAll: () => [], closest: () => node, reset() { node.resets = (node.resets || 0) + 1; }, reportValidity: () => true, focus() {},
    };
    node.elements = new Proxy({}, { get: (target, key) => (typeof key === 'string' ? (target[key] ??= make('input')) : undefined) });
    return node;
  };
  const root = make('section');
  root.dataset = { claimableUrl: '/gcare/api/user/voucher-claims/claimable', claimsUrl: '/gcare/api/user/voucher-claims', accountUrl: '/gcare/user/voucher-account', loginUrl: '/gcare/login' };
  const calls = [];
  const view = { location: { assign(url) { calls.push(['assign', url]); } }, TableCore: {
    getCoreRowModel: () => () => ({}),
    createTable(options) {
      const table = { options, setOptions(update) { table.options = update(table.options); },
        getRowModel: () => ({ rows: (table.options.data || []).map(original => ({ id: table.options.getRowId(original), original })) }) };
      return table;
    } } };
  const doc = {
    defaultView: view, body: { classList: { add() {}, remove() {} }, children: [], append() {} }, createElement: tag => make(tag),
    querySelector: selector => (selector === '[data-voucher-claims]' ? root : selector.includes('csrf-token') ? { content: 'tok' } : selector.includes('csrf-header') ? { content: 'X-CSRF-TOKEN' } : null),
  };
  const find = (node, predicate) => {
    for (const child of node.children) { if (predicate(child)) return child; const found = find(child, predicate); if (found) return found; }
    return null;
  };
  return { doc, root, live, calls, node: selector => root.querySelector(selector), find };
}
const response = (body, status = 200) => ({ ok: status < 400, status, json: async () => body });
const settle = () => new Promise(resolve => setTimeout(resolve, 10));
const A = '11111111-1111-4111-8111-111111111111', B = '22222222-2222-4222-8222-222222222222', C = '33333333-3333-4333-8333-333333333333';
const usage = (id, caregiver) => ({ matchRequestId: id, caregiverId: caregiver, careStartAt: 1700000000000, careEndAt: 1700003600000, categoryCode: 'support-a', amount: 30000, amountRuleId: 'r', amountVersion: 1 });
const claimable = (items, extra = {}) => ({ items, total: items.length, page: 0, size: 20, maxItemsPerClaim: 50, categoryCode: 'support-a', unitAmount: 30000, account: { ready: true, reason: null }, ...extra });
const claimsPage = { items: [], total: 0, page: 0, size: 10 };
const claimBody = { claimId: A, status: 'SUBMITTED', submittedAt: 1, totalAmount: 60000, itemCount: 2, categoryCode: 'support-a', items: [] };

// A fetch stub that serves the lists and records writes; `post` decides the answer to a claim submission.
function server(state, post) {
  const writes = [];
  globalThis.fetch = async (url, options = {}) => {
    state.signals.push(options.signal);
    if (options.method === 'POST') { writes.push({ url, options }); return post(writes.length, String(url)); }
    if (String(url).startsWith('/gcare/api/user/voucher-claims/claimable')) { state.requests.push(String(url)); return response(state.claimable); }
    if (String(url).startsWith('/gcare/api/user/voucher-claims?')) { state.claimLoads = (state.claimLoads || 0) + 1; return response(state.claimsPage ?? claimsPage); }
    return response({}, 404);
  };
  return writes;
}
async function open(swalAnswer = true, fixture = claimable([usage(A, 'cg-1'), usage(B, 'cg-2'), usage(C, 'cg-3')])) {
  const env = dom();
  const state = { signals: [], requests: [], claimable: fixture };
  const fired = [];
  const dialog = { fire: async options => { fired.push(options); return { isConfirmed: swalAnswer }; }, getPopup: () => null, close() {} };
  const swal = { fire: dialog.fire, mixin: () => dialog };
  return { ...env, state, fired, swal, start: () => registerVoucherClaims(env.doc, swal) };
}
function tick(env) {
  const body = env.node('[data-claimable-table]').querySelector('tbody');
  const box = id => env.find(body, child => child.dataset?.id === id);
  const choose = (id, checked = true) => { const checkbox = box(id); checkbox.checked = checked; body.handlers.change({ target: checkbox }); };
  return { body, box, choose };
}

test('modules ignore unrelated pages', () => {
  assert.equal(typeof registerVoucherClaims({ querySelector: () => null }, {}), 'function');
});

test('lists claimable usages from the server with query parameters and shows account readiness', async () => {
  const env = await open(true, claimable([usage(A, 'cg-1'), usage(B, 'cg-2'), usage(C, 'cg-3')], { size: 50 }));
  const old = globalThis.fetch;
  server(env.state, () => response(claimBody, 201));
  try {
    env.node('[data-claim-filters]').elements.size.value = '50';
    env.node('[data-claim-filters]').elements.q.value = ' cg ';
    const release = env.start();
    await settle();
    assert.match(env.state.requests[0], /page=0/);
    assert.match(env.state.requests[0], /size=50/);
    assert.match(env.state.requests[0], /q=cg/);
    assert.match(env.state.requests[0], /sort=careEndAt%2Cdesc/);
    const { body } = tick(env);
    assert.equal(body.children.length, 3);
    assert.match(env.node('[data-account-notice]').textContent, /준비되었습니다/);
    assert.match(env.node('[data-claim-status]').textContent, /3건/);
    release();
  } finally { globalThis.fetch = old; }
});

test('an account that is not ready blocks submission and explains why', async () => {
  const env = await open(true, claimable([usage(A, 'cg-1')], { account: { ready: false, reason: 'NO_ACCOUNT' } }));
  const old = globalThis.fetch;
  server(env.state, () => response(claimBody, 201));
  try {
    const release = env.start();
    await settle();
    tick(env).choose(A);
    assert.match(env.node('[data-account-notice]').textContent, /입금계좌를 먼저 등록/);
    assert.equal(env.node('[data-claim-submit]').disabled, true);
    release();
  } finally { globalThis.fetch = old; }
});

test('selection shows the amount preview, keeps the limit and submits after SweetAlert2 confirmation with an idempotency key', async () => {
  const env = await open();
  const old = globalThis.fetch;
  const writes = server(env.state, () => response(claimBody, 201));
  try {
    const release = env.start();
    await settle();
    const { choose } = tick(env);
    choose(B); choose(A);
    assert.match(env.node('[data-claim-summary]').textContent, /선택 2건/);
    assert.match(env.node('[data-claim-summary]').textContent, /60,000원/);
    assert.equal(env.node('[data-claim-submit]').disabled, false);
    const form = env.node('[data-claim-form]');
    form.elements.note.value = ' 메모 ';
    form.elements.visibility.value = 'INTERNAL';
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(env.fired.length, 1);
    assert.equal(writes.length, 1);
    const { options } = writes[0];
    assert.equal(options.method, 'POST');
    assert.match(options.headers['Idempotency-Key'], /^[0-9a-f-]{36}$/);
    assert.equal(options.headers['X-CSRF-TOKEN'], 'tok');
    assert.deepEqual(JSON.parse(options.body), { matchRequestIds: [A, B], note: { body: '메모', visibility: 'INTERNAL' } });
    assert.match(env.node('[data-claim-feedback]').textContent, /청구를 제출했습니다/);
    assert.match(env.node('[data-claim-summary]').textContent, /선택한 이용내역이 없습니다/);
    release();
  } finally { globalThis.fetch = old; }
});

test('cancelling the confirmation sends nothing', async () => {
  const env = await open(false);
  const old = globalThis.fetch;
  const writes = server(env.state, () => response(claimBody, 201));
  try {
    const release = env.start();
    await settle();
    tick(env).choose(A);
    await env.node('[data-claim-form]').handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(env.fired.length, 1);
    assert.equal(writes.length, 0);
    assert.match(env.node('[data-claim-summary]').textContent, /선택 1건/);
    release();
  } finally { globalThis.fetch = old; }
});

test('an unknown outcome is retried with the same key and a changed selection gets a new one', async () => {
  const env = await open();
  const old = globalThis.fetch;
  const writes = server(env.state, count => { if (count === 1) throw new TypeError('network'); return response(claimBody, 200); });
  try {
    const release = env.start();
    await settle();
    const { choose } = tick(env);
    choose(A);
    const form = env.node('[data-claim-form]');
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.match(env.node('[data-claim-feedback]').textContent, /중복 없이/);
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(writes.length, 2);
    assert.equal(writes[0].options.headers['Idempotency-Key'], writes[1].options.headers['Idempotency-Key']);
    const first = writes[0].options.headers['Idempotency-Key'];
    // After success the selection is cleared; a new selection is a new request.
    tick(env).choose(B);
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.notEqual(writes[2].options.headers['Idempotency-Key'], first);
    release();
  } finally { globalThis.fetch = old; }
});

test('a duplicate usage answer is explained, clears the selection and reloads the lists', async () => {
  const env = await open();
  const old = globalThis.fetch;
  const writes = server(env.state, () => response({ code: 'VOUCHER_USAGE_ALREADY_CLAIMED', matchRequestIds: [A] }, 409));
  try {
    const release = env.start();
    await settle();
    tick(env).choose(A);
    const before = env.state.requests.length;
    await env.node('[data-claim-form]').handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(writes.length, 1);
    assert.match(env.node('[data-claim-feedback]').textContent, /이미 청구된 이용내역/);
    assert.ok(env.state.requests.length > before, 'the claimable list is fetched again');
    assert.match(env.node('[data-claim-summary]').textContent, /선택한 이용내역이 없습니다/);
    release();
  } finally { globalThis.fetch = old; }
});

test('a session that ended locks the page and goes to login', async () => {
  const env = await open();
  const old = globalThis.fetch;
  server(env.state, () => response({}, 401));
  try {
    const release = env.start();
    await settle();
    tick(env).choose(A);
    await env.node('[data-claim-form]').handlers.submit({ preventDefault() {} });
    await settle();
    assert.deepEqual(env.calls, [['assign', '/gcare/login']]);
    assert.equal(env.node('[data-claim-submit]').disabled, true);
    release();
  } finally { globalThis.fetch = old; }
});

test('cleanup aborts requests and removes every listener', async () => {
  const env = await open();
  const old = globalThis.fetch;
  server(env.state, () => response(claimBody, 201));
  try {
    const release = env.start();
    await settle();
    assert.ok(env.live.size > 0);
    release();
    release();
    assert.deepEqual([...env.live], []);
    assert.ok(env.state.signals.length > 0);
  } finally { globalThis.fetch = old; }
});

// ---- cancellation of own claims (ICARE-39)
const submittedClaim = { claimId: A, status: 'SUBMITTED', submittedAt: 1700000000000, totalAmount: 60000, itemCount: 2, categoryCode: 'support-a', cancelledAt: null };
const cancelledClaim = { ...submittedClaim, claimId: B, status: 'CANCELLED', cancelledAt: 1700000100000 };
const withClaims = (items) => ({ items, total: items.length, page: 0, size: 10 });
function cancelButtons(env) {
  const tbody = env.node('[data-claims-table]').querySelector('tbody');
  const buttons = [];
  const walk = node => { for (const child of node.children) { if (child.dataset?.claimCancelId) buttons.push(child); walk(child); } };
  walk(tbody);
  return { tbody, buttons };
}

test('claim list shows status labels and a cancel button only for SUBMITTED claims', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim, cancelledClaim, { ...submittedClaim, claimId: C, status: 'APPROVED' }]);
  const old = globalThis.fetch;
  server(env.state, () => response({}, 200));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    assert.equal(buttons.length, 1);
    assert.equal(buttons[0].dataset.claimCancelId, A);
    assert.match(buttons[0].attrs['aria-label'], /취소/);
    const labels = tbody.children.map(tr => tr.children[3].textContent);
    assert.deepEqual(labels, ['제출됨', '취소됨', '승인됨']);
    release();
  } finally { globalThis.fetch = old; }
});

test('cancel waits for the SweetAlert2 confirmation, posts with CSRF, then fetches the lists again', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  const writes = server(env.state, () => response({ ...submittedClaim, status: 'CANCELLED', cancelledAt: 5 }, 200));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    const loadsBefore = env.state.claimLoads, claimableBefore = env.state.requests.length;
    await tbody.handlers.click({ target: buttons[0] });
    await settle();
    assert.equal(env.fired.length, 1);
    assert.equal(env.fired[0].showCancelButton, true);
    assert.equal(writes.length, 1);
    assert.equal(writes[0].url, `/gcare/api/user/voucher-claims/${A}/cancel`);
    assert.equal(writes[0].options.method, 'POST');
    assert.equal(writes[0].options.headers['X-CSRF-TOKEN'], 'tok');
    assert.ok(env.state.claimLoads > loadsBefore, 'own claims are fetched again');
    assert.ok(env.state.requests.length > claimableBefore, 'the claimable usages are fetched again');
    assert.match(env.node('[data-claim-feedback]').textContent, /청구를 취소했습니다/);
    release();
  } finally { globalThis.fetch = old; }
});

test('dismissing the cancel confirmation sends nothing and returns focus to the button', async () => {
  const env = await open(false);
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  const writes = server(env.state, () => response({}, 200));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    let focused = 0;
    buttons[0].focus = () => { focused++; };
    await tbody.handlers.click({ target: buttons[0] });
    await settle();
    assert.equal(env.fired.length, 1);
    assert.equal(writes.length, 0);
    assert.equal(focused, 1);
    release();
  } finally { globalThis.fetch = old; }
});

test('a second click while a cancellation is running does not send a second request', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  const writes = server(env.state, () => new Promise(resolve => setTimeout(() => resolve(response({ ...submittedClaim, status: 'CANCELLED' }, 200)), 30)));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    const first = tbody.handlers.click({ target: buttons[0] });
    const second = tbody.handlers.click({ target: buttons[0] });
    await Promise.all([first, second]);
    await settle();
    assert.equal(writes.length, 1);
    assert.equal(env.fired.length, 1);
    release();
  } finally { globalThis.fetch = old; }
});

test('a claim that can no longer be cancelled is explained and the lists are fetched again', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  const writes = server(env.state, () => response({ code: 'VOUCHER_CLAIM_NOT_CANCELLABLE' }, 409));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    const loadsBefore = env.state.claimLoads;
    await tbody.handlers.click({ target: buttons[0] });
    await settle();
    assert.equal(writes.length, 1);
    assert.match(env.node('[data-claim-feedback]').textContent, /취소할 수 없는 상태/);
    assert.ok(env.state.claimLoads > loadsBefore);
    release();
  } finally { globalThis.fetch = old; }
});

test('an ended session during cancellation locks the page and goes to login', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  server(env.state, () => response({}, 401));
  try {
    const release = env.start();
    await settle();
    const { tbody, buttons } = cancelButtons(env);
    await tbody.handlers.click({ target: buttons[0] });
    await settle();
    assert.deepEqual(env.calls, [['assign', '/gcare/login']]);
    release();
  } finally { globalThis.fetch = old; }
});

test('the claim detail offers cancellation for a SUBMITTED claim and refreshes after it', async () => {
  const env = await open();
  env.state.claimsPage = withClaims([submittedClaim]);
  const old = globalThis.fetch;
  const writes = server(env.state, () => response({ ...submittedClaim, status: 'CANCELLED', cancelledAt: 5 }, 200));
  const base = globalThis.fetch;
  let current = { ...submittedClaim, items: [] };
  globalThis.fetch = async (url, options = {}) => (String(url) === `/gcare/api/user/voucher-claims/${A}` ? response(current) : base(url, options));
  try {
    const release = env.start();
    await settle();
    const detail = env.node('[data-claim-detail]').querySelector('[data-claim-detail-body]');
    const { tbody } = cancelButtons(env);
    const show = env.find(tbody, child => child.dataset?.claimId === A);
    await tbody.handlers.click({ target: show });
    await settle();
    const button = env.find(detail, child => child.dataset?.claimCancelId === A);
    assert.ok(button, 'detail has a cancel button');
    current = { ...submittedClaim, status: 'CANCELLED', cancelledAt: 5, items: [] };
    await detail.handlers.click({ target: button });
    await settle();
    assert.equal(writes.length, 1);
    assert.match(detail.children[0].textContent, /취소됨/);
    assert.equal(env.find(detail, child => child.dataset?.claimCancelId === A), null);
    release();
  } finally { globalThis.fetch = old; }
});

test('own claim detail shows the rejection reason and the effective payout date and amount as text only', async () => {
  const { processingLines } = await import('../src/main/frontend/voucher-claims.js');
  assert.deepEqual(processingLines({ status: 'REJECTED', rejectReason: '<b>사본 불일치</b>' }), ['반려 사유: <b>사본 불일치</b>']);
  assert.deepEqual(processingLines({ status: 'PAID', payout: { paidOn: '2026-10-15', amount: 28000 } }), ['지급일 2026-10-15 · 지급액 28,000원']);
  assert.deepEqual(processingLines({ status: 'APPROVED', rejectReason: null, payout: null }), []);
  assert.deepEqual(processingLines({ status: 'PAID', payout: { paidOn: 5, amount: 'x' } }), []);
  assert.deepEqual(processingLines(null), []);
});
