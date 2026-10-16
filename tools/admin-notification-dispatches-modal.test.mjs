import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-notification-dispatches.html', import.meta.url), 'utf8');
const NOW = Date.now();

test('page markup: the dispatch detail is a KRDS modal dialog, not a panel under the list', () => {
  const modal = template.match(/<section[^>]*data-detail[ >][^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="nd-detail-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b/);
  assert.match(template, /<h2 id="nd-detail-title" class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
  assert.match(template, /data-detail-body/);
});

function harness() {
  const d = fakeDocument(), calls = [], gates = {};
  const root = d.el('section', { 'data-admin-notification-dispatches': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/nd', loginUrl: '/login' });
  const form = d.el('form', { 'data-table-filters': '' }, root);
  const field = value => Object.assign(new El(d, 'input'), { value, setCustomValidity() {} });
  form.elements = { size: field('20'), q: field(''), status: field(''), channel: field(''), eventKind: field(''), recipientMemberId: field(''), createdFrom: field(''), createdTo: field('') };
  d.el('button', { 'data-table-search': '' }, form);
  const retry = d.el('button', { 'data-table-retry': '' }, root);
  const status = d.el('p', { 'data-table-status': '' }, root);
  d.el('ul', { 'data-stats-list': '' }, root); d.el('p', { 'data-stats-status': '' }, root);
  d.el('button', { 'data-process-due': '' }, root);
  const table = d.el('table', { 'data-dispatch-table': '' }, root);
  d.el('thead', {}, table);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-table-prev': '' }, root); d.el('button', { 'data-table-next': '' }, root); d.el('span', { 'data-table-page': '' }, root);
  const modal = d.el('section', { 'data-detail': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-detail-title': '', tabindex: '-1' }, modal);
  const detailBody = d.el('div', { 'data-detail-body': '' }, modal);
  const close = d.el('button', { 'data-detail-close': '' }, modal);
  d.el('button', { 'data-detail-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  d.querySelector = sel => sel === '[data-admin-notification-dispatches]' ? root : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const json = (value, code = 200) => ({ ok: code < 400, status: code, json: async () => value });
  const item = id => ({ dispatchId: id, createdAt: NOW, businessSendKey: 'K:' + id, eventKind: 'MATCH_REQUESTED', channel: 'SMS', recipientMemberId: 'u1', status: 'SENT', attemptCount: 1, lastResultCode: null });
  const state = { fail: false };
  const fetcher = async url => {
    const key = 'GET ' + url.split('?')[0]; calls.push(key);
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/nd/stats') return json({ total: 0, byStatus: {}, attemptsByResult: {}, byChannel: {} });
    if (key === 'GET /api/nd') return json({ items: [item('d1'), item('d2')], total: 2, page: 0, size: 20 });
    if (state.fail) return json({}, 500);
    return json({ dispatchId: key.split('/')[3], businessSendKey: 'K', channel: 'SMS', status: 'SENT', attemptCount: 1, recipientMemberId: 'u1', createdAt: NOW, nextAttemptAt: null, attempts: [] });
  };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = d.defaultView;
    let release;
    try { const m = await import('../src/main/frontend/admin-notification-dispatches.js'); release = m.registerAdminNotificationDispatches(d, { fire: async () => ({}) }); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const open = id => body.querySelectorAll('button').find(b => b.getAttribute('data-detail-id') === id);
  return { d, status, retry, modal, title, detailBody, close, calls, gates, state, withApp, open, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('상세 marks only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body);
    const gate = h.gates['GET /api/nd/d1'] = deferred();
    h.open('d1').dispatch('click'); await ticks();
    assert.equal(h.open('d1').getAttribute('aria-busy'), 'true');
    assert.match(h.open('d1').textContent, /불러오는 중/);
    assert.equal(h.open('d2').disabled, false);
    assert.notEqual(h.open('d2').getAttribute('aria-busy'), 'true');
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.d.activeElement, h.title);
    assert.ok(h.detailBody.children.length > 0);
    assert.equal(h.open('d1').textContent, '상세');
  });
});

test('Esc and the close button hide the modal and return focus to the clicked row button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open('d1').dispatch('click'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.d.activeElement, h.open('d1'));
    h.open('d2').dispatch('click'); await ticks();
    h.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.d.activeElement, h.open('d2'));
  });
});

test('a failed detail fetch keeps the modal closed and reports inline', async () => {
  const h = harness(); await h.withApp(async () => {
    h.state.fail = true;
    h.open('d1').dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.status.textContent.length > 0 && !/조회 결과/.test(h.status.textContent));
    assert.equal(h.open('d1').textContent, '상세');
  });
});
