import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const read = name => readFileSync(new URL('../src/main/webapp/WEB-INF/templates/' + name, import.meta.url), 'utf8');

for (const [page, formWord] of [['review-categories.html', 'targetKind'], ['voucher-categories.html', 'name']]) {
  test(`${page}: the editor form is a KRDS modal with a footer submit tied to the form and a separate 새 작성 button`, () => {
    const template = read(page);
    const modal = template.match(/<section[^>]*data-category-modal[^>]*>/)[0];
    for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="category-modal-title"']) assert.ok(modal.includes(part), part);
    assert.doesNotMatch(modal, /\bhidden\b/);
    assert.match(template, /<h2 id="category-modal-title"[^>]*class="modal-title"[^>]*tabindex="-1"/);
    for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
    assert.match(template, /<form id="category-form" data-category-form/);
    assert.match(template, /<button type="submit" form="category-form" data-category-save/);
    assert.match(template, new RegExp('name="' + formWord + '"'));
    const beforeModal = template.slice(0, template.indexOf('data-category-modal'));
    assert.match(beforeModal, /<button type="button" data-category-new/, 'the new button stays on the page, outside the dialog');
  });
}

const NOW = Date.now();
function harness({ dialogResult = { isConfirmed: true }, detailStatus = 200 } = {}) {
  const d = fakeDocument(), calls = [], gates = {}, fired = [], bodies = [], headers = [];
  const root = d.el('section', { 'data-review-categories': '' }, d.body);
  root.hasAttribute = name => root.getAttribute(name) !== null;
  Object.assign(root.dataset, { apiUrl: '/api/cat', historyBaseUrl: '/admin/cat', loginUrl: '/login' });
  const field = (value = '') => Object.assign(new El(d, 'input'), { value });
  const filters = d.el('form', { 'data-table-filters': '' }, root);
  filters.elements = { q: field(), size: field('20'), targetKind: field(), status: field() };
  filters.reportValidity = () => true;
  d.el('button', { 'data-table-search': '' }, root); d.el('button', { 'data-table-retry': '' }, root);
  const status = d.el('p', { 'data-table-status': '' }, root);
  const table = d.el('table', { 'data-category-table': '' }, root);
  d.el('thead', {}, table);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-table-prev': '' }, root); d.el('button', { 'data-table-next': '' }, root); d.el('span', { 'data-table-page': '' }, root);
  const newButton = d.el('button', { 'data-category-new': '' }, root);
  const modal = d.el('section', { 'data-category-modal': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-category-title': '', tabindex: '-1' }, modal);
  d.el('p', { 'data-category-policy': '' }, modal);
  const link = d.el('a', { 'data-category-publication': '' }, modal); link.hidden = true;
  const feedback = d.el('p', { 'data-category-feedback': '' }, modal);
  const editor = d.el('form', { 'data-category-form': '' }, modal);
  editor.elements = { code: field(), name: field(), targetKind: field() };
  for (const control of Object.values(editor.elements)) editor.append(control);
  editor.reset = () => { for (const control of Object.values(editor.elements)) control.value = ''; };
  editor.reportValidity = () => true;
  d.el('fieldset', { 'data-category-fields': '' }, modal);
  const save = d.el('button', { 'data-category-save': '' }, modal);
  d.el('button', { 'data-category-publish': '' }, modal);
  const close = d.el('button', { 'data-category-close': '' }, modal);
  d.el('button', { 'data-category-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  const csrf = [{ content: 'tok' }, { content: 'X-CSRF' }];
  d.querySelector = sel => sel === '[data-review-categories]' ? root : sel.includes('csrf-token') ? csrf[0] : sel.includes('csrf-header') ? csrf[1] : null;
  const win = Object.assign(new EventTarget(), { TableCore: realTableCore(), location: { assign() {} } });
  d.defaultView = win;
  const json = (value, code = 200) => ({ ok: code < 400, status: code, json: async () => value });
  const item = (code, name) => ({ code, name, targetKind: 'PROFILE', status: 'DRAFT', revision: 0, updatedAt: NOW });
  let name1 = '기준1';
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key); if (options.body) { bodies.push(JSON.parse(options.body)); headers.push(options.headers); }
    if (gates[key]) await gates[key].promise;
    if (key === 'GET /api/cat') return json({ items: [item('c1', name1), item('c2', '기준2')], total: 2, page: 0, size: 20 });
    if (key.endsWith('/publication-policy')) return json({ publicationAvailable: false, policyVersion: null });
    if (method === 'PUT') { name1 = JSON.parse(options.body).name; return json({ ...item('c1', name1), revision: 1 }); }
    if (detailStatus !== 200) return json({}, detailStatus);
    return json(item(key.split('/')[3], key.includes('c1') ? name1 : '기준2'));
  };
  const dialog = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; }, getHtmlContainer: () => null, close() {} };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = win;
    let release;
    try { const m = await import('../src/main/frontend/review-categories.js'); release = m.registerReviewCategories(d, dialog); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const edit = code => body.querySelectorAll('button').find(b => b.dataset.categoryCode === code && b.dataset.categoryAction === 'edit');
  return { d, status, modal, title, feedback, editor, save, close, newButton, calls, bodies, headers, gates, fired, withApp, edit, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('확인·수정 marks only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body);
    const gate = h.gates['GET /api/cat/c1'] = deferred();
    h.edit('c1').dispatch('click'); await ticks();
    assert.equal(h.edit('c1').getAttribute('aria-busy'), 'true');
    assert.match(h.edit('c1').textContent, /불러오는 중/);
    assert.equal(h.edit('c2').disabled, false);
    assert.notEqual(h.edit('c2').getAttribute('aria-busy'), 'true');
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.ok(h.d.activeElement === h.editor.elements.name || h.d.activeElement === h.title);
    assert.equal(h.editor.elements.code.value, 'c1');
    assert.equal(h.edit('c1').textContent, '확인·수정');
    assert.equal(h.edit('c1').getAttribute('aria-busy'), null);
  });
});

test('Esc on a clean form closes the modal and returns focus to the clicked row button without asking', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('c1').dispatch('click'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.fired.length, 0);
    assert.ok(h.d.activeElement === h.edit('c1'));
  });
});

test('closing a changed form asks first; declining keeps the modal and the input, confirming closes and restores focus', async () => {
  let answer = { isConfirmed: false };
  const h = harness({ dialogResult: () => answer }); await h.withApp(async () => {
    h.edit('c1').dispatch('click'); await ticks();
    h.editor.elements.name.value = '바뀐 이름'; h.editor.dispatch('input'); await ticks();
    h.close.dispatch('click'); await ticks();
    assert.equal(h.fired.length, 1);
    assert.equal(h.isOpen(), true);
    assert.equal(h.editor.elements.name.value, '바뀐 이름');
    answer = { isConfirmed: true };
    h.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.edit('c1'));
  });
});

test('saving still waits for the SweetAlert2 confirm, sends PUT with CSRF and revision, closes, refreshes the list and highlights the row', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('c1').dispatch('click'); await ticks();
    h.editor.elements.name.value = '새 이름'; h.editor.dispatch('input');
    h.editor.dispatch('submit'); await ticks(30);
    assert.equal(h.fired.length, 1);
    assert.deepEqual(h.bodies[0], { name: '새 이름', targetKind: 'PROFILE', expectedRevision: 0 });
    assert.equal(h.headers[0]['X-CSRF'], 'tok');
    const put = h.calls.indexOf('PUT /api/cat/c1');
    assert.ok(put > 0 && h.calls.slice(put + 1).includes('GET /api/cat'), 'list refetched');
    assert.equal(h.isOpen(), false);
    assert.ok(h.edit('c1').closest('tr').classList.has('record-row-saved'));
    assert.ok(h.d.activeElement === h.edit('c1'));
    assert.match(h.status.textContent, /저장했습니다/);
  });
});

test('declining the save confirm sends nothing and keeps the modal open', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.edit('c1').dispatch('click'); await ticks();
    h.editor.dispatch('submit'); await ticks(20);
    assert.equal(h.calls.some(c => c.startsWith('PUT')), false);
    assert.equal(h.isOpen(), true);
  });
});

test('새 작성 opens an empty form in the modal and Esc returns focus to the new button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.newButton.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.editor.elements.code.value, '');
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.newButton);
  });
});

test('a failed detail fetch keeps the modal closed and reports inline and in a SweetAlert2 dialog', async () => {
  const h = harness({ detailStatus: 500 }); await h.withApp(async () => {
    h.edit('c1').dispatch('click'); await ticks(20);
    assert.equal(h.isOpen(), false);
    assert.ok(h.status.textContent.length > 0 && !/조회 결과/.test(h.status.textContent));
    assert.equal(h.fired.at(-1).icon, 'error');
    assert.equal(h.edit('c1').getAttribute('aria-busy'), null);
  });
});
