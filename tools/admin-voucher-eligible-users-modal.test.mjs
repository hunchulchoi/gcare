import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fakeDocument, El, ticks } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-voucher-eligible-users.html', import.meta.url), 'utf8');
const NOW = Date.now();

test('page markup: the eligible-user edit form is a KRDS modal with a footer submit tied to the form', () => {
  const modal = template.match(/<section[^>]*data-eligible-edit-panel[^>]*>/)[0];
  for (const part of ['krds-modal', 'record-modal', 'role="dialog"', 'aria-modal="true"', 'aria-labelledby="eligible-edit-title"']) assert.ok(modal.includes(part), part);
  assert.doesNotMatch(modal, /\bhidden\b/);
  assert.match(template, /<h2 id="eligible-edit-title" class="modal-title"[^>]*tabindex="-1"/);
  for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close', 'ico-popup-close']) assert.match(template, new RegExp(cls), cls);
  assert.match(template, /<form id="eligible-edit-form" data-eligible-edit-form/);
  assert.match(template, /<button type="submit" form="eligible-edit-form" data-eligible-edit-save/);
  for (const name of ['memberId', 'categoryCode', 'validFrom', 'validTo']) assert.match(template, new RegExp('id="eligible-edit-[a-z]+" name="' + name + '"'), name);
});

function harness({ dialogResult = { isConfirmed: true }, putStatus = 200 } = {}) {
  const d = fakeDocument(), calls = [], fired = [], bodies = [];
  const root = d.el('section', { 'data-admin-voucher-eligible': '' }, d.body);
  Object.assign(root.dataset, { apiUrl: '/api/el', uploadUrl: '/api/up', loginUrl: '/login' });
  const field = value => Object.assign(new El(d, 'input'), { value });
  const filters = d.el('form', { 'data-eligible-filters': '' }, root);
  filters.elements = { size: field('20'), sort: field('memberId,asc'), q: field(''), categoryCodeFilter: field(''), status: field('APPROVED'), validOnFilter: field('') };
  filters.checkValidity = () => true;
  d.el('button', { 'data-eligible-retry': '' }, root);
  const notice = d.el('p', { 'data-eligible-status': '' }, root);
  const table = d.el('table', { 'data-eligible-table': '' }, root);
  const body = d.el('tbody', {}, table);
  d.el('button', { 'data-eligible-prev': '' }, root); d.el('button', { 'data-eligible-next': '' }, root); d.el('span', { 'data-eligible-page': '' }, root);
  const registerForm = d.el('form', { 'data-eligible-register': '' }, root);
  d.el('fieldset', { 'data-eligible-register-fields': '' }, root); d.el('button', { 'data-eligible-register-save': '' }, root); d.el('p', { 'data-eligible-register-feedback': '' }, root);
  const uploadForm = d.el('form', { 'data-eligible-upload': '' }, root);
  d.el('fieldset', { 'data-eligible-upload-fields': '' }, root); d.el('button', { 'data-eligible-upload-save': '' }, root); d.el('p', { 'data-eligible-upload-feedback': '' }, root);
  const modal = d.el('section', { 'data-eligible-edit-panel': '', role: 'dialog' }, root);
  const title = d.el('h2', { 'data-eligible-edit-title': '', tabindex: '-1' }, modal);
  const feedback = d.el('p', { 'data-eligible-edit-feedback': '' }, modal);
  const form = d.el('form', { 'data-eligible-edit-form': '' }, modal);
  form.checkValidity = () => true;
  for (const name of ['memberId', 'categoryCode', 'validFrom', 'validTo']) form[name] = field('');
  form.reset = () => { for (const name of ['memberId', 'categoryCode', 'validFrom', 'validTo']) form[name].value = ''; };
  d.el('fieldset', { 'data-eligible-edit-fields': '' }, modal);
  const save = d.el('button', { 'data-eligible-edit-save': '' }, modal);
  const cancel = d.el('button', { 'data-eligible-edit-cancel': '' }, modal);
  d.el('button', { 'data-eligible-edit-x': '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  void registerForm; void uploadForm;
  const csrf = [{ content: 'tok' }, { content: 'X-CSRF' }];
  d.querySelector = sel => sel === '[data-admin-voucher-eligible]' ? root : sel.includes('csrf-token') ? csrf[0] : sel.includes('csrf-header') ? csrf[1] : null;
  d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const json = (value, code = 200) => ({ ok: code < 400, status: code, json: async () => value });
  const user = (id, category) => ({ memberId: id, categoryCode: category, eligibilityStatus: 'APPROVED', approvedAt: NOW, validFrom: null, validTo: null, revision: 3 });
  let category = 'A';
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key); if (options.body) bodies.push(JSON.parse(options.body));
    if (key === 'GET /api/el') return json({ items: [user('m1', category), user('m2', 'B')], total: 2, page: 0, size: 20 });
    if (method === 'PUT') { if (putStatus === 200) category = JSON.parse(options.body).categoryCode; return json(putStatus === 200 ? user('m1', category) : { code: 'X' }, putStatus); }
    return json({}, 404);
  };
  const dialog = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; }, getPopup: () => null, close() {} };
  const swal = { fire: dialog.fire, mixin: () => dialog };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = d.defaultView;
    let release;
    try { const m = await import('../src/main/frontend/admin-voucher-eligible-users.js'); release = m.registerAdminVoucherEligibleUsers(d, swal); await ticks(); await work(release); }
    finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const edit = id => body.querySelectorAll('button').find(b => b.dataset.eligibleAction === 'edit' && b.dataset.memberId === id);
  return { d, notice, modal, title, feedback, form, save, cancel, calls, bodies, fired, withApp, edit, body, isOpen: () => modal.classList.has('shown') && modal.classList.has('in') };
}

test('수정 opens the edit form in a modal under body, filled from the row', async () => {
  const h = harness(); await h.withApp(async () => {
    assert.ok(h.modal.parent === h.d.body);
    h.edit('m1').dispatch('click'); await ticks();
    assert.equal(h.isOpen(), true);
    assert.ok(h.d.activeElement === h.title);
    assert.equal(h.form.memberId.value, 'm1');
    assert.equal(h.form.categoryCode.value, 'A');
  });
});

test('Esc on a clean form closes the modal and returns focus to the clicked 수정 button without asking', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(h.isOpen(), false);
    assert.equal(h.fired.length, 0);
    assert.ok(h.d.activeElement === h.edit('m1'));
  });
});

test('closing a changed form asks first; declining keeps the modal and the input', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.form.categoryCode.value = 'Z'; h.form.dispatch('input'); await ticks();
    h.cancel.dispatch('click'); await ticks();
    assert.equal(h.fired.length, 1);
    assert.equal(h.isOpen(), true);
    assert.equal(h.form.categoryCode.value, 'Z');
  });
});

test('closing a changed form after confirming discards it and restores focus', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.form.categoryCode.value = 'Z'; h.form.dispatch('input'); await ticks();
    h.cancel.dispatch('click'); await ticks();
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.edit('m1'));
  });
});

test('saving still waits for the SweetAlert2 confirm, sends PUT with CSRF and revision, closes, refreshes and highlights the row', async () => {
  const h = harness(); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.form.categoryCode.value = 'Z'; h.form.dispatch('input');
    h.form.dispatch('submit'); await ticks(20);
    assert.equal(h.fired.length, 1);
    assert.deepEqual(h.bodies[0], { expectedRevision: 3, categoryCode: 'Z', validFrom: null, validTo: null });
    const put = h.calls.indexOf('PUT /api/el/m1');
    assert.ok(put > 0 && h.calls.slice(put + 1).includes('GET /api/el'));
    assert.equal(h.isOpen(), false);
    assert.ok(h.d.activeElement === h.edit('m1'));
    assert.ok(h.edit('m1').closest('tr').classList.has('record-row-saved'));
    assert.match(h.notice.textContent, /수정했습니다/);
  });
});

test('declining the save confirm sends nothing and keeps the modal open', async () => {
  const h = harness({ dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.form.dispatch('submit'); await ticks(20);
    assert.equal(h.calls.some(c => c.startsWith('PUT')), false);
    assert.equal(h.isOpen(), true);
  });
});

test('a validation failure from the server is shown inside the modal and the form stays open', async () => {
  const h = harness({ putStatus: 400 }); await h.withApp(async () => {
    h.edit('m1').dispatch('click'); await ticks();
    h.form.dispatch('submit'); await ticks(20);
    assert.equal(h.isOpen(), true);
    assert.ok(h.feedback.textContent.length > 0);
  });
});
