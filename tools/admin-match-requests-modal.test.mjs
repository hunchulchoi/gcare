import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-match-requests.html', import.meta.url), 'utf8');
const ID1 = '11111111-1111-4111-8111-111111111111';
const ID2 = '22222222-2222-4222-8222-222222222222';
const NOW = Date.now();

test('page markup: the match detail is a KRDS modal dialog, not a panel under the list', () => {
  const modal = template.match(/<section[^>]*data-match-detail[^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="match-detail-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b/);
  assert.match(template, /<h2 id="match-detail-title" class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
  assert.equal((template.match(/krds-table-wrap scroll/g) || []).length, 3, 'list and both detail tables scroll inside their own wrapper');
});

function build() {
  const d = fakeDocument();
  const root = d.el('section', { 'data-admin-match-requests': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/m', loginUrl: '/login' });
  const filters = d.el('form', { 'data-match-filters': '' }, root);
  const field = value => Object.assign(new El(d, 'select'), { value });
  filters.elements = { size: field('20'), sort: field('createdAt,desc'), status: field(''), q: field(''), fromAt: field(''), toAt: field('') };
  filters.checkValidity = () => true;
  const notice = d.el('p', { 'data-match-status': '' }, root);
  const table = d.el('table', { 'data-match-table': '' }, root);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-match-prev': '' }, root); d.el('button', { 'data-match-next': '' }, root); d.el('span', { 'data-match-page': '' }, root);
  const modal = d.el('section', { 'data-match-detail': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-detail-title': '', tabindex: '-1' }, modal);
  const status = d.el('p', { 'data-detail-status': '' }, modal);
  const summary = d.el('dl', { 'data-detail-summary': '' }, modal);
  const actions = d.el('div', { 'data-detail-actions': '' }, modal); actions.hidden = true;
  const cancel = d.el('button', { 'data-match-cancel': '' }, actions);
  const events = d.el('table', { 'data-detail-events': '' }, modal), eventBody = d.el('tbody', {}, events);
  const audits = d.el('table', { 'data-detail-audits': '' }, modal), auditBody = d.el('tbody', {}, audits);
  // The stub selector engine has no descendant combinator.
  const query = El.prototype.querySelector;
  modal.querySelector = sel => sel === '[data-detail-events] tbody' ? eventBody : sel === '[data-detail-audits] tbody' ? auditBody : query.call(modal, sel);
  const close = d.el('button', { 'data-detail-close': '' }, modal);
  d.el('button', { 'data-detail-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  return { d, root, notice, body, modal, title, status, actions, cancel, close, summary };
}

function harness({ dialogResult = { isConfirmed: true, value: '  사유  ' }, detailStatus = 'CONFIRMED' } = {}) {
  const f = build(), calls = [], bodies = [], headers = [], fired = [], gates = {};
  const csrf = [{ content: 'tok' }, { content: 'X-CSRF' }];
  f.d.querySelector = sel => sel === '[data-admin-match-requests]' ? f.root : sel.includes('csrf-token') ? csrf[0] : sel.includes('csrf-header') ? csrf[1] : null;
  f.d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const json = (value, status = 200) => ({ ok: status < 400, status, json: async () => value });
  const request = (id, status) => ({ matchRequestId: id, demandId: ID1, demandSnapshotId: ID2, memberId: 'u1', memberName: '홍길동', caregiverId: 'cg1', caregiverName: null, status, createdAt: NOW - 3e6, updatedAt: NOW - 2e6, careStartAt: NOW + 1e6, careEndAt: NOW + 2e6, cancelCause: null, cancelReason: null, confirmDeadlineAt: null });
  let status = detailStatus;
  const state = { failDetail: false };
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key); if (options.body) { bodies.push(JSON.parse(options.body)); headers.push(options.headers); }
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/m') return json({ items: [request(ID1, status), request(ID2, 'REQUESTED')], total: 2, page: 0, size: 20, nameSearchAvailable: true });
    if (method === 'POST') { status = 'CANCELLED'; return json({ changed: true }); }
    if (state.failDetail) return json({}, 500);
    const id = url.split('/')[3];
    return json({ request: request(id, status), events: [], audits: [] });
  };
  const swal = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; } };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = f.d.defaultView;
    let release;
    try { const m = await import('../src/main/frontend/admin-match-requests.js'); release = m.registerAdminMatchRequests(f.d, swal); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const open = id => f.body.querySelectorAll('button').find(b => b.dataset.id === id);
  return { f, calls, bodies, headers, fired, gates, state, withApp, open, isOpen: () => f.modal.classList.has('shown') && f.modal.classList.has('in') };
}

test('상세 shows only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.equal(h.f.modal.parent, h.f.d.body);
    assert.match(h.f.body.textContent, /홍길동 \(u1\)/, 'user column shows name beside id');
    assert.match(h.f.body.textContent, /cg1/);
    const gate = h.gates[`GET /api/m/${ID1}`] = deferred();
    h.open(ID1).dispatch('click'); await ticks();
    assert.equal(h.open(ID1).getAttribute('aria-busy'), 'true');
    assert.match(h.open(ID1).textContent, /불러오는 중/);
    assert.equal(h.open(ID2).disabled, false);
    assert.notEqual(h.open(ID2).getAttribute('aria-busy'), 'true');
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.f.d.activeElement, h.f.title);
    assert.equal(h.f.actions.hidden, false);
    assert.ok(h.f.summary.children.length > 0);
    assert.equal(h.open(ID1).textContent, '상세');
    assert.equal(h.open(ID1).getAttribute('aria-busy'), null);
  });
});

test('Esc and the close button hide the modal and return focus to the clicked row button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open(ID1).dispatch('click'); await ticks();
    h.f.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.f.d.activeElement, h.open(ID1));
    h.open(ID2).dispatch('click'); await ticks();
    h.f.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.f.d.activeElement, h.open(ID2));
  });
});

test('관리자 취소 still waits for the SweetAlert2 reason, posts with CSRF and the expected status, refreshes and keeps the modal open', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open(ID1).dispatch('click'); await ticks();
    h.f.cancel.dispatch('click'); await ticks(20);
    assert.equal(h.fired[0].input, 'textarea');
    const post = h.calls.indexOf(`POST /api/m/${ID1}/cancel`);
    assert.ok(post > 0);
    assert.deepEqual(h.bodies[0], { reason: '사유', expectedStatus: 'CONFIRMED' });
    assert.equal(h.headers[0]['X-CSRF'], 'tok');
    assert.ok(h.calls.slice(post + 1).includes(`GET /api/m/${ID1}`), 'detail is fetched again after the cancel');
    assert.equal(h.isOpen(), true);
    assert.equal(h.f.actions.hidden, true, 'a cancelled request offers no further cancellation');
  });
});

test('dismissing the SweetAlert2 reason dialog sends nothing', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.open(ID1).dispatch('click'); await ticks();
    h.f.cancel.dispatch('click'); await ticks(20);
    assert.equal(h.calls.some(c => c.startsWith('POST')), false);
    assert.equal(h.isOpen(), true);
  });
});

test('a failed detail fetch keeps the modal closed and reports inline', async () => {
  const h = harness(); await h.withApp(async () => {
    h.state.failDetail = true;
    h.open(ID1).dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.match(h.f.notice.textContent, /상세를 불러오지 못했습니다/);
    assert.equal(h.open(ID1).textContent, '상세');
  });
});
