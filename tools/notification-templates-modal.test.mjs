import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/notification-templates.html', import.meta.url), 'utf8');

test('page markup: the template editor is a KRDS modal with a footer submit tied to the form and a separate 새 작성본 button', () => {
  const modal = template.match(/<section[^>]*data-template-modal[^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="template-modal-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b/);
  assert.match(template, /<h2 id="template-modal-title"[^>]*class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
  assert.match(template, /<form id="template-form" data-template-form/);
  assert.match(template, /<button type="submit" form="template-form" data-template-save/);
  assert.match(template.slice(0, template.indexOf('data-template-modal')), /<button type="button" data-template-new/);
  for (const name of ['code', 'version', 'name', 'channel', 'eventKind', 'body']) assert.match(template, new RegExp('name="' + name + '"'), name);
});

function harness({ dialogResult = { isConfirmed: true }, detailStatus = 200 } = {}) {
  const d = fakeDocument(), calls = [], gates = {}, fired = [], bodies = [], headers = [];
  const root = d.el('section', { 'data-notification-template-editor': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/tpl', loginUrl: '/login' });
  const field = (value = '') => Object.assign(new El(d, 'input'), { value });
  const status = d.el('p', { 'data-table-status': '', tabindex: '-1' }, root);
  const filters = d.el('form', { 'data-table-filters': '' }, root);
  const tbody = d.el('tbody', {}, d.el('table', {}, root));
  const newButton = d.el('button', { 'data-template-new': '' }, root);
  newButton.hasAttribute = name => name === 'data-template-new'; // the stub element has no hasAttribute
  const modal = d.el('section', { 'data-template-modal': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-template-title': '', tabindex: '-1' }, modal);
  const feedback = d.el('p', { 'data-template-feedback': '' }, modal);
  const form = d.el('form', { 'data-template-form': '' }, modal);
  form.elements = { code: field(), version: field(), name: field(), channel: field(), eventKind: field('REVIEW_ITEM_DECIDED'), body: field() };
  for (const control of Object.values(form.elements)) form.append(control);
  form.reset = () => { for (const [key, control] of Object.entries(form.elements)) control.value = key === 'eventKind' ? 'REVIEW_ITEM_DECIDED' : ''; };
  form.reportValidity = () => true;
  d.el('fieldset', { 'data-template-fields': '' }, modal);
  const save = d.el('button', { 'data-template-save': '' }, modal);
  d.el('button', { 'data-template-archive': '' }, modal);
  const close = d.el('button', { 'data-template-close': '' }, modal);
  d.el('button', { 'data-template-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  const csrf = [{ content: 'tok' }, { content: 'X-CSRF' }];
  d.querySelector = sel => sel === '[data-notification-template-editor]' ? root : sel.includes('csrf-token') ? csrf[0] : sel.includes('csrf-header') ? csrf[1] : null;
  const win = Object.assign(new EventTarget(), { TableCore: { createTable() {}, getCoreRowModel() {} }, location: { assign() {} } });
  d.defaultView = win;
  const rowButton = code => tbody.querySelectorAll('button').find(b => b.dataset.templateCode === code);
  const renderRows = () => {
    tbody.replaceChildren();
    for (const code of ['t1', 't2']) {
      const tr = d.el('tr', {}, tbody), b = d.el('button', {}, d.el('td', {}, tr));
      b.dataset.templateCode = code; b.dataset.templateVersion = '1'; b.textContent = '확인·수정';
    }
  };
  renderRows();
  // The real list refreshes asynchronously and announces it with table:rendered.
  filters.requestSubmit = () => setTimeout(() => { renderRows(); root.dispatch('table:rendered'); }, 5);
  const json = (value, code = 200) => ({ ok: code < 400, status: code, json: async () => value });
  const record = (code, revision) => ({ templateCode: code, templateVersion: 1, revision, status: 'DRAFT', name: '이름' + code, channel: 'SMS', eventKind: 'REVIEW_ITEM_DECIDED', body: '본문' });
  let revision = 0;
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url;
    calls.push(key); if (options.body) { bodies.push(JSON.parse(options.body)); headers.push(options.headers); }
    if (gates[key]) await gates[key].promise;
    if (method === 'PUT') { revision = 1; return json(record('t1', 1)); }
    if (detailStatus !== 200) return json({}, detailStatus);
    return json(record(url.split('/')[3], revision));
  };
  const dialog = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; }, getHtmlContainer: () => null, close() {} };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = win;
    let release;
    try { const m = await import('../src/main/frontend/notification-templates.js'); release = m.registerNotificationTemplateEditor(d, dialog); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const edit = code => { const event = { detail: { code, version: 1, trigger: rowButton(code) } }; root.dispatch('template:edit', event); };
  return { d, root, status, modal, title, feedback, form, save, close, newButton, calls, bodies, headers, gates, fired, withApp, edit, rowButton, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('확인·수정 marks only the clicked button as loading, opens the modal after the fetch and moves it under body', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body);
    const gate = h.gates['GET /api/tpl/t1/versions/1'] = deferred();
    h.edit('t1'); await ticks();
    assert.equal(h.rowButton('t1').getAttribute('aria-busy'), 'true');
    assert.match(h.rowButton('t1').textContent, /불러오는 중/);
    assert.notEqual(h.rowButton('t2').getAttribute('aria-busy'), 'true');
    assert.equal(h.rowButton('t2').disabled, false);
    assert.equal(h.isOpen(), false);
    gate.resolve(); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.form.elements.code.value, 't1');
    assert.equal(h.rowButton('t1').textContent, '확인·수정');
    assert.equal(h.rowButton('t1').getAttribute('aria-busy'), null);
  });
});

test('Esc on a clean form closes the modal and returns focus to the clicked row button without asking', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('t1'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.fired.length, 0);
    assert.ok(h.d.activeElement === h.rowButton('t1'));
  });
});

test('closing a changed form asks first; declining keeps the modal and the input, confirming closes and restores focus', async () => {
  let answer = { isConfirmed: false };
  const h = harness({ dialogResult: () => answer }); await h.withApp(async () => {
    h.edit('t1'); await ticks();
    h.form.elements.name.value = '바뀐 이름'; h.form.dispatch('input'); await ticks();
    h.close.dispatch('click'); await ticks();
    assert.equal(h.fired.length, 1);
    assert.equal(h.isOpen(), true);
    assert.equal(h.form.elements.name.value, '바뀐 이름');
    answer = { isConfirmed: true };
    h.close.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.rowButton('t1'));
  });
});

test('saving still waits for the SweetAlert2 confirm, sends PUT with CSRF and revision, closes, refreshes the list and highlights the row', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('t1'); await ticks();
    h.form.elements.name.value = '새 이름'; h.form.dispatch('input');
    h.form.dispatch('submit'); await ticks(30); await new Promise(resolve => setTimeout(resolve, 30));
    assert.equal(h.fired.length, 1);
    assert.deepEqual(h.bodies[0], { name: '새 이름', channel: 'SMS', eventKind: 'REVIEW_ITEM_DECIDED', body: '본문', expectedRevision: 0 });
    assert.equal(h.headers[0]['X-CSRF'], 'tok');
    assert.equal(h.isOpen(), false);
    assert.ok(h.rowButton('t1').closest('tr').classList.has('record-row-saved'));
    assert.ok(h.d.activeElement === h.rowButton('t1'));
    assert.match(h.status.textContent, /저장했습니다/);
  });
});

test('declining the save confirm sends nothing and keeps the modal open', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.edit('t1'); await ticks();
    h.form.dispatch('submit'); await ticks(20);
    assert.equal(h.calls.some(c => c.startsWith('PUT')), false);
    assert.equal(h.isOpen(), true);
  });
});

test('새 작성본 opens an empty form in the modal and Esc returns focus to the new button', async () => {
  const h = harness(); await h.withApp(async () => {
    h.newButton.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), true);
    assert.equal(h.form.elements.code.value, '');
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.newButton);
  });
});

test('a failed detail fetch keeps the modal closed and reports inline and in a SweetAlert2 dialog', async () => {
  const h = harness({ detailStatus: 404 }); await h.withApp(async () => {
    h.edit('t1'); await ticks(20);
    assert.equal(h.isOpen(), false);
    assert.match(h.status.textContent, /찾을 수 없습니다/);
    assert.equal(h.fired.at(-1).icon, 'error');
    assert.equal(h.rowButton('t1').getAttribute('aria-busy'), null);
  });
});
