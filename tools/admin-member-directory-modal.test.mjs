import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-member-directory.html', import.meta.url), 'utf8');
const NOW = Date.now();

test('page markup: the member detail is a KRDS modal dialog, not a panel under the list', () => {
  const modal = template.match(/<section[^>]*data-directory-detail[^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="directory-detail-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b|consent-notice/);
  assert.match(template, /<h2 id="directory-detail-title" class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
});

function harness() {
  const d = fakeDocument(), calls = [], gates = {};
  const root = d.el('section', { 'data-admin-directory': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/dir', loginUrl: '/login', source: 'DEMAND_SOURCE' });
  const filters = d.el('form', { 'data-directory-filters': '' }, root);
  const field = value => Object.assign(new El(d, 'select'), { value });
  filters.elements = { size: field('20'), sort: field('memberId,asc'), q: field('') };
  filters.checkValidity = () => true;
  const notice = d.el('p', { 'data-directory-status': '' }, root);
  const table = d.el('table', { 'data-directory-table': '' }, root);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-directory-prev': '' }, root); d.el('button', { 'data-directory-next': '' }, root); d.el('span', { 'data-directory-page': '' }, root);
  const modal = d.el('section', { 'data-directory-detail': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-directory-detail-title': '', tabindex: '-1' }, modal);
  const status = d.el('p', { 'data-directory-detail-status': '' }, modal);
  const list = d.el('dl', { 'data-directory-detail-list': '' }, modal);
  const links = d.el('ul', { 'data-directory-detail-links': '' }, modal);
  const close = d.el('button', { 'data-directory-detail-close': '' }, modal);
  d.el('button', { 'data-directory-detail-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  d.querySelector = sel => sel === '[data-admin-directory]' ? root : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const json = (value, status = 200) => ({ ok: status < 400, status, json: async () => value });
  const item = id => ({ memberId: id, displayName: '이름' + id, enabled: true, demandCount: 2, activeDemandCount: 1, childCount: 1, activeChildCount: 1, updatedAt: NOW });
  const state = { fail: false };
  const fetcher = async (url) => {
    const key = 'GET ' + url.split('?')[0]; calls.push(key);
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/dir') return json({ source: 'DEMAND_SOURCE', nameSearchAvailable: true, memberDirectoryAvailable: true, items: [item('m1'), item('m2')], total: 2, page: 0, size: 20 });
    if (state.fail) return json({}, 500);
    const id = key.split('/')[3];
    return json({ memberId: id, displayName: '이름' + id, enabled: true, demands: { count: 2, activeCount: 1 }, children: { count: 1, activeCount: 1 }, satisfactionReviews: { count: 0, completedCount: 0 },
      voucher: { registered: false }, matchRequests: { total: 0, byStatus: {} }, links: [{ rel: 'matchRequests', path: '/admin/match-requests' }] });
  };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = d.defaultView;
    let release;
    try { const m = await import('../src/main/frontend/admin-member-directory.js'); release = m.registerAdminMemberDirectory(d, {}); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const open = id => body.querySelectorAll('button').find(b => b.dataset.id === id);
  return { d, notice, modal, title, status, list, links, close, calls, gates, state, withApp, open, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('상세 보기 marks only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.equal(h.modal.parent, h.d.body);
    const gate = h.gates['GET /api/dir/m1'] = deferred();
    h.open('m1').dispatch('click'); await ticks();
    assert.equal(h.open('m1').getAttribute('aria-busy'), 'true');
    assert.match(h.open('m1').textContent, /불러오는 중/);
    assert.equal(h.open('m2').disabled, false);
    assert.notEqual(h.open('m2').getAttribute('aria-busy'), 'true');
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.d.activeElement, h.title);
    assert.ok(h.list.children.length > 0);
    assert.equal(h.links.children.length, 1);
    assert.equal(h.open('m1').textContent, '상세 보기');
  });
});

test('Esc and the close button hide the modal and return focus to the clicked row button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.open('m1').dispatch('click'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.d.activeElement, h.open('m1'));
    h.open('m2').dispatch('click'); await ticks();
    h.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.d.activeElement, h.open('m2'));
  });
});

test('a failed detail fetch keeps the modal closed and reports inline', async () => {
  const h = harness(); await h.withApp(async () => {
    h.state.fail = true;
    h.open('m1').dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.match(h.notice.textContent, /상세를 불러오지 못했습니다/);
    assert.equal(h.open('m1').textContent, '상세 보기');
  });
});
