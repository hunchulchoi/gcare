import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-voucher-claims.html', import.meta.url), 'utf8');
const NOW = Date.now();

test('page markup: the claim detail is a KRDS modal with the processing actions in its footer', () => {
  const modal = template.match(/<section[^>]*data-claim-detail[^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="vc-detail-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b/);
  assert.match(template, /<h2 id="vc-detail-title" class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
  const footer = template.slice(template.indexOf('class="modal-btn'));
  for (const hook of ['data-action-approve', 'data-action-reject', 'data-detail-close']) assert.ok(footer.includes(hook), hook);
  for (const hook of ['data-payout-form', 'data-detail-items', 'data-detail-proofs', 'data-detail-payouts', 'data-detail-notes']) assert.match(template, new RegExp(hook), hook);
});

function harness({ dialogResult = { isConfirmed: true } } = {}) {
  const d = fakeDocument(), calls = [], gates = {}, fired = [], headers = [];
  const root = d.el('section', { 'data-admin-voucher-claims': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/vc', notesUrl: '/api/notes', loginUrl: '/login' });
  const form = d.el('form', { 'data-table-filters': '' }, root);
  const field = value => Object.assign(new El(d, 'input'), { value, setCustomValidity() {} });
  form.elements = { size: field('20'), q: field(''), status: field(''), memberId: field(''), categoryCode: field(''), submittedFrom: field(''), submittedTo: field('') };
  d.el('button', { 'data-table-search': '' }, form);
  d.el('button', { 'data-table-retry': '' }, root); d.el('button', { 'data-export': '' }, root); d.el('button', { 'data-bulk-approve': '' }, root);
  const status = d.el('p', { 'data-table-status': '' }, root); d.el('p', { 'data-table-summary': '' }, root);
  const table = d.el('table', { 'data-claims-table': '' }, root);
  d.el('thead', {}, table);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-table-prev': '' }, root); d.el('button', { 'data-table-next': '' }, root); d.el('span', { 'data-table-page': '' }, root);
  const modal = d.el('section', { 'data-claim-detail': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-detail-title': '', tabindex: '-1' }, modal);
  const detailStatus = d.el('p', { 'data-detail-status': '' }, modal);
  d.el('dl', { 'data-detail-header': '' }, modal);
  const actions = d.el('div', { 'data-detail-actions': '' }, modal); actions.hidden = true;
  const approve = d.el('button', { 'data-action-approve': '' }, actions);
  d.el('button', { 'data-action-reject': '' }, actions);
  const items = d.el('table', { 'data-detail-items': '' }, modal); d.el('thead', {}, items); const itemsBody = d.el('tbody', {}, items);
  d.el('dl', { 'data-detail-account': '' }, modal); d.el('ul', { 'data-detail-proofs': '' }, modal); d.el('ol', { 'data-detail-payouts': '' }, modal); d.el('ol', { 'data-detail-notes': '' }, modal);
  const payoutForm = d.el('form', { 'data-payout-form': '' }, modal); payoutForm.hidden = true;
  payoutForm.elements = {};
  d.el('div', { 'data-payout-difference': '' }, payoutForm);
  const close = d.el('button', { 'data-detail-close': '' }, modal);
  d.el('button', { 'data-detail-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  // The stub selector engine has no descendant combinator.
  const query = El.prototype.querySelector;
  modal.querySelector = sel => sel === '[data-detail-items] tbody' ? itemsBody : query.call(modal, sel);
  const csrf = [{ content: 'tok' }, { content: 'X-CSRF' }];
  d.querySelector = sel => sel === '[data-admin-voucher-claims]' ? root : sel.includes('csrf-token') ? csrf[0] : sel.includes('csrf-header') ? csrf[1] : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const json = (value, code = 200) => ({ ok: code < 400, status: code, json: async () => value });
  const state = { status: 'SUBMITTED', fail: false };
  const row = id => ({ claimId: id, memberId: 'u1', submittedAt: NOW, categoryCode: 'A', itemCount: 1, totalAmount: 1000, status: state.status });
  const detail = id => ({ claimId: id, memberId: 'u1', status: state.status, submittedAt: NOW, categoryCode: 'A', itemCount: 1, totalAmount: 1000, items: [], account: null, payouts: [], workNotes: { subjectType: 'VOUCHER_CLAIM', subjectId: id } });
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key); if (options.headers) headers.push(options.headers);
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/vc') return json({ items: [row('c1'), row('c2')], total: 2, page: 0, size: 20, summary: { claimCount: 2, itemCount: 2, amountSum: 2000, byStatus: {} } });
    if (key === 'GET /api/notes') return json({ items: [] });
    if (method === 'POST') { state.status = 'APPROVED'; return json({ changed: true }); }
    if (state.fail) return json({}, 500);
    return json(detail(key.split('/')[3]));
  };
  const swal = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; } };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = d.defaultView;
    let release;
    try { const m = await import('../src/main/frontend/admin-voucher-claims.js'); release = m.registerAdminVoucherClaims(d, swal); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const open = id => body.querySelectorAll('button').find(b => b.dataset.openDetail === id);
  return { d, status, modal, title, detailStatus, actions, approve, close, calls, gates, fired, headers, state, withApp, open, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('상세 보기 marks only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body);
    const gate = h.gates['GET /api/vc/c1'] = deferred();
    h.open('c1').dispatch('click'); await ticks();
    assert.equal(h.open('c1').getAttribute('aria-busy'), 'true');
    assert.match(h.open('c1').textContent, /불러오는 중/);
    assert.equal(h.open('c2').disabled, false);
    assert.notEqual(h.open('c2').getAttribute('aria-busy'), 'true');
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.ok(h.d.activeElement === h.title);
    assert.equal(h.actions.hidden, false, 'a submitted claim offers 승인/반려');
    assert.equal(h.open('c1').textContent, '상세 보기');
  });
});

test('Esc and the close button hide the modal and return focus to the clicked row button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open('c1').dispatch('click'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.open('c1'));
    h.open('c2').dispatch('click'); await ticks();
    h.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.open('c2'));
  });
});

test('승인 inside the modal still waits for the SweetAlert2 confirm, posts with CSRF, refreshes the list and detail and keeps the modal open', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open('c1').dispatch('click'); await ticks();
    h.approve.dispatch('click'); await ticks(20);
    assert.equal(h.fired.length, 1);
    const post = h.calls.indexOf('POST /api/vc/c1/approve');
    assert.ok(post > 0);
    assert.equal(h.headers.find(x => x['X-CSRF'])['X-CSRF'], 'tok');
    const after = h.calls.slice(post + 1);
    assert.ok(after.includes('GET /api/vc'), 'list refreshed');
    assert.ok(after.includes('GET /api/vc/c1'), 'detail refreshed');
    assert.equal(h.isOpen(), true);
    assert.equal(h.actions.hidden, true, 'an approved claim no longer offers 승인/반려');
    assert.match(h.detailStatus.textContent, /승인했습니다/, 'the result is announced inside the modal');
  });
});

test('dismissing the SweetAlert2 confirm sends nothing', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.open('c1').dispatch('click'); await ticks();
    h.approve.dispatch('click'); await ticks(20);
    assert.equal(h.calls.some(c => c.startsWith('POST')), false);
    assert.equal(h.isOpen(), true);
  });
});

test('a failed detail fetch keeps the modal closed and reports inline', async () => {
  const h = harness(); await h.withApp(async () => {
    h.state.fail = true;
    h.open('c1').dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.status.textContent.length > 0);
    assert.equal(h.open('c1').textContent, '상세 보기');
  });
});
