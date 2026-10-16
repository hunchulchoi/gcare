import test from 'node:test';
import assert from 'node:assert/strict';
import { fakeDocument, El, ticks, deferred } from './fixtures/fake-dom.mjs';
import { realTableCore } from './real-table-core.mjs';

const ID1 = '11111111-1111-4111-8111-111111111111';
const ID2 = '22222222-2222-4222-8222-222222222222';
const DEMAND = '33333333-3333-4333-8333-333333333333';
const SNAP = '44444444-4444-4444-8444-444444444444';
const NOW = Date.now();

const screens = [
  {
    name: 'satisfaction-reviews', fn: 'registerSatisfactionReviews', hook: 'data-satisfaction-reviews', prefix: 'review',
    baseKey: 'reviewBaseUrl', suffix: 'satisfaction-review', notFound: 'SATISFACTION_REVIEW_NOT_FOUND', registeredKey: 'reviewRegistered',
    title: { view: '만족도·후기 보기', edit: '만족도·후기 수정', new: '만족도·후기 작성' }, savedWord: '후기',
    controls: ['usageFlag', 'score', 'unusedReasonCode', 'reviewText'], defaults: { usageFlag: 'USED', score: '', unusedReasonCode: '', reviewText: '' },
    record: id => ({ matchRequestId: id, caregiverId: 'cg1', reviewerMemberId: 'u1', completed: true, editable: true, revision: 1, editableUntil: NOW + 1e8,
      policyFinal: false, voucherClaimEligible: false, voucherPolicyConnected: true, reviewedAt: NOW, completedAt: NOW, createdAt: NOW, updatedAt: NOW,
      reviewText: '좋았어요', usageFlag: 'USED', score: 4, unusedReasonCode: null }),
    edit: form => { form.elements.score.value = '5'; form.elements.score.dispatch('input'); },
    expectBody: body => assert.equal(body.score, 5),
  },
  {
    name: 'activity-reports', fn: 'registerActivityReports', hook: 'data-activity-reports', prefix: 'report',
    baseKey: 'reportBaseUrl', suffix: 'activity-report', notFound: 'ACTIVITY_REPORT_NOT_FOUND', registeredKey: 'reportRegistered',
    title: { view: '활동 실적 보기', edit: '활동 실적 수정', new: '활동 실적 작성' }, savedWord: '실적',
    controls: ['activityFlag', 'inactiveReasonCode'], defaults: { activityFlag: 'ACTIVE', inactiveReasonCode: '' },
    record: id => ({ matchRequestId: id, reporterMemberId: 'cg1', editable: true, revision: 1, editableUntil: NOW + 1e8, reasonCodesFinal: false,
      reportedAt: NOW, createdAt: NOW, updatedAt: NOW, activityFlag: 'ACTIVE', inactiveReasonCode: null }),
    edit: form => { form.elements.activityFlag.value = 'INACTIVE'; form.elements.inactiveReasonCode.value = 'USER_NO_SHOW'; form.elements.activityFlag.dispatch('input'); },
    expectBody: body => assert.equal(body.activityFlag, 'INACTIVE'),
  },
];

function build(screen) {
  const p = screen.prefix, d = fakeDocument();
  const root = d.el('section', { [screen.hook]: '' }, d.body);
  Object.assign(root.dataset, { listUrl: '/api/list', [screen.baseKey]: '/api/base', loginUrl: '/login' });
  const filters = d.el('form', { ['data-' + p + '-filters']: '' }, root);
  filters.elements = { size: Object.assign(new El(d, 'select'), { value: '20' }) };
  const retry = d.el('button', { 'data-list-retry': '' }, filters);
  const notice = d.el('p', { 'data-list-status': '' }, root);
  const feedback = d.el('p', { ['data-' + p + '-feedback']: '', tabindex: '-1' }, root);
  const table = d.el('table', { ['data-' + p + '-table']: '' }, root);
  const body = d.el('tbody', {}, table);
  const prev = d.el('button', { ['data-' + p + '-prev']: '' }, root);
  const next = d.el('button', { ['data-' + p + '-next']: '' }, root);
  d.el('span', { ['data-' + p + '-page']: '' }, root);
  const modal = d.el('section', { ['data-' + p + '-modal']: '', role: 'dialog' }, root);
  const title = d.el('h2', { ['data-' + p + '-modal-title']: '', tabindex: '-1' }, modal);
  const modalFeedback = d.el('p', { ['data-' + p + '-modal-feedback']: '' }, modal);
  d.el('p', { ['data-' + p + '-selection']: '' }, modal);
  d.el('p', { ['data-' + p + '-detail']: '' }, modal);
  const form = d.el('form', { ['data-' + p + '-form']: '' }, modal);
  const fields = d.el('fieldset', { ['data-' + p + '-fields']: '' }, form);
  form.elements = {};
  for (const name of screen.controls) form.elements[name] = d.el('input', { name }, fields);
  form.reset = () => { for (const name of screen.controls) form.elements[name].value = screen.defaults[name]; };
  form.reset();
  for (const group of ['score-group', 'reason-group']) d.el('div', { ['data-' + p + '-' + group]: '' }, fields);
  const save = d.el('button', { type: 'submit', ['data-' + p + '-save']: '' }, modal);
  const edit = d.el('button', { ['data-' + p + '-edit']: '' }, modal);
  const cancel = d.el('button', { ['data-' + p + '-cancel']: '' }, modal);
  const close = d.el('button', { ['data-' + p + '-close']: '' }, modal);
  d.el('div', { class: 'modal-back' }, modal).classList.add('modal-back');
  return { d, root, filters, retry, notice, feedback, body, prev, next, modal, title, modalFeedback, form, fields, save, edit, cancel, close };
}

function harness(screen, { editable = true, dialogResult = { isConfirmed: true }, responses = {} } = {}) {
  const f = build(screen);
  const calls = [], bodies = [], fired = [], gates = {};
  const csrf = { content: 'tok' };
  f.d.querySelector = sel => sel === `[${screen.hook}]` ? f.root : sel.includes('csrf') ? csrf : null;
  f.d.defaultView = { TableCore: realTableCore(), location: { assign() {} } };
  const registered = new Set([ID1]);
  const json = (value, status = 200) => ({ ok: status < 400, status, json: async () => value });
  const row = (id, i) => ({ matchRequestId: id, demandId: DEMAND, demandSnapshotId: SNAP, caregiverId: 'cg1', displayLabel: '김○○ 돌보미', status: 'CONFIRMED',
    createdAt: NOW - 3e6 - i, careStartAt: NOW - 2e6, careEndAt: NOW - 1e6, [screen.registeredKey]: registered.has(id) });
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET', key = method + ' ' + url.split('?')[0];
    calls.push(key);
    if (options.body) bodies.push(JSON.parse(options.body));
    if (gates[key]) await gates[key].promise;
    if (responses[key]) return responses[key]();
    if (key === 'GET /api/list') return json({ items: [row(ID1, 0), row(ID2, 1)], total: 2, page: 0, size: 20 });
    const id = url.split('/')[3];
    if (method === 'GET') return registered.has(id) ? json({ ...screen.record(id), editable }) : json({ code: screen.notFound }, 404);
    registered.add(id);
    return json({ ...screen.record(id), editable: true, revision: 2 }, method === 'POST' ? 201 : 200);
  };
  const dialog = { fire: async o => { fired.push(o); return typeof dialogResult === 'function' ? dialogResult(o) : dialogResult; }, getPopup: () => null, close() {} };
  const swal = { fire: dialog.fire, mixin: () => dialog };
  const withApp = async work => {
    const old = [globalThis.fetch, globalThis.window];
    globalThis.fetch = fetcher; globalThis.window = f.d.defaultView;
    let release;
    try {
      const module = await import(`../src/main/frontend/${screen.name}.js`);
      release = module[screen.fn](f.d, swal); await ticks(); await work(release);
    } finally { release?.(); [globalThis.fetch, globalThis.window] = old; }
  };
  const button = (id, action) => f.body.querySelectorAll('button').find(b => b.dataset.id === id && b.dataset.action === action);
  const open = f.modal.classList;
  return { f, calls, bodies, fired, gates, withApp, button, isOpen: () => open.has('shown') && open.has('in') };
}

for (const screen of screens) {
  const name = screen.name;

  test(`${name}: registered rows offer 보기 and 수정, unregistered rows offer 작성, and no inline form is left on the page`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      assert.ok(h.button(ID1, 'view') && h.button(ID1, 'edit'));
      assert.equal(h.button(ID1, 'view').textContent, '보기');
      assert.equal(h.button(ID1, 'edit').textContent, '수정');
      assert.equal(h.button(ID2, 'new').textContent, '작성');
      assert.equal(h.button(ID2, 'view'), undefined);
      assert.equal(h.isOpen(), false);
      assert.equal(h.f.modal.parent, h.f.d.body, 'the dialog lives directly under body so the page can be inert');
    });
  });

  test(`${name}: 보기 shows only the clicked button as loading, ignores repeat clicks and opens a read-only modal with a 수정 button`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      const gate = h.gates[`GET /api/base/${ID1}/${screen.suffix}`] = deferred();
      h.button(ID1, 'view').dispatch('click'); await ticks();
      const loading = h.button(ID1, 'view');
      assert.equal(loading.getAttribute('aria-busy'), 'true');
      assert.match(loading.textContent, /불러오는 중/);
      for (const other of [h.button(ID1, 'edit'), h.button(ID2, 'new')]) {
        assert.equal(other.disabled, false);
        assert.notEqual(other.getAttribute('aria-busy'), 'true');
      }
      assert.equal(h.isOpen(), false);
      loading.dispatch('click'); await ticks();
      gate.resolve(); await ticks();
      assert.equal(h.calls.filter(c => c.startsWith('GET /api/base')).length, 1);
      assert.equal(h.isOpen(), true);
      assert.equal(h.f.title.textContent, screen.title.view);
      assert.equal(h.f.fields.disabled, true);
      assert.equal(h.f.save.hidden, true);
      assert.equal(h.f.edit.hidden, false);
      assert.equal(h.f.d.activeElement, h.f.title);
      assert.ok(h.f.d.body.classList.has('record-modal-open'));
      assert.equal(h.button(ID1, 'view').getAttribute('aria-busy'), 'false');
    });
  });

  test(`${name}: 수정 opens the editable form and hides the 수정 switch`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      h.button(ID1, 'edit').dispatch('click'); await ticks();
      assert.equal(h.isOpen(), true);
      assert.equal(h.f.title.textContent, screen.title.edit);
      assert.equal(h.f.fields.disabled, false);
      assert.equal(h.f.save.hidden, false);
      assert.equal(h.f.edit.hidden, true);
    });
  });

  test(`${name}: 수정 on a review that can no longer be edited opens read-only without a 수정 switch`, async () => {
    const h = harness(screen, { editable: false }); await h.withApp(async () => {
      h.button(ID1, 'edit').dispatch('click'); await ticks();
      assert.equal(h.f.title.textContent, screen.title.view);
      assert.equal(h.f.fields.disabled, true);
      assert.equal(h.f.edit.hidden, true);
      assert.ok(h.f.modalFeedback.textContent.length > 0);
    });
  });

  test(`${name}: 작성 on an unregistered row opens an empty form`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      h.button(ID2, 'new').dispatch('click'); await ticks();
      assert.equal(h.isOpen(), true);
      assert.equal(h.f.title.textContent, screen.title.new);
      assert.equal(h.f.fields.disabled, false);
      assert.equal(h.f.save.hidden, false);
    });
  });

  test(`${name}: the 수정 switch turns the same read-only modal into the edit form`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      h.button(ID1, 'view').dispatch('click'); await ticks();
      const requests = h.calls.length;
      h.f.edit.dispatch('click'); await ticks();
      assert.equal(h.f.title.textContent, screen.title.edit);
      assert.equal(h.f.fields.disabled, false);
      assert.equal(h.f.save.hidden, false);
      assert.equal(h.f.edit.hidden, true);
      assert.equal(h.calls.length, requests, 'switching modes does not refetch');
    });
  });

  test(`${name}: Esc closes a clean modal, releases the page and returns focus to the clicked button`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      h.button(ID1, 'view').dispatch('click'); await ticks();
      h.f.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
      assert.equal(h.isOpen(), false);
      assert.equal(h.f.d.body.classList.has('record-modal-open'), false);
      assert.equal(h.fired.length, 0);
      assert.equal(h.f.d.activeElement, h.button(ID1, 'view'));
    });
  });

  test(`${name}: closing after edits asks first and stays open when the user keeps editing`, async () => {
    let answer = false;
    const h = harness(screen, { dialogResult: () => ({ isConfirmed: answer }) }); await h.withApp(async () => {
      h.button(ID1, 'edit').dispatch('click'); await ticks();
      screen.edit(h.f.form);
      h.f.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
      assert.equal(h.fired.length, 1);
      assert.equal(h.isOpen(), true);
      answer = true;
      h.f.close.dispatch('click'); await ticks();
      assert.equal(h.fired.length, 2);
      assert.equal(h.isOpen(), false);
      assert.equal(h.f.d.activeElement, h.button(ID1, 'edit'));
    });
  });

  test(`${name}: saving confirms, sends the change with CSRF, closes the modal, refreshes the list and highlights the row`, async () => {
    const h = harness(screen); await h.withApp(async () => {
      h.button(ID1, 'edit').dispatch('click'); await ticks();
      screen.edit(h.f.form);
      const listCalls = h.calls.filter(c => c === 'GET /api/list').length;
      h.f.form.dispatch('submit'); await ticks(12);
      assert.ok(h.fired.some(o => /수정/.test(o.title)), 'asks for confirmation through SweetAlert2');
      assert.ok(h.calls.includes(`PUT /api/base/${ID1}/${screen.suffix}`));
      screen.expectBody(h.bodies[0]);
      assert.equal(h.bodies[0].expectedRevision, 1);
      assert.equal(h.isOpen(), false);
      assert.equal(h.calls.filter(c => c === 'GET /api/list').length, listCalls + 1);
      assert.match(h.f.feedback.textContent, new RegExp(screen.savedWord));
      const tr = h.button(ID1, 'view').closest('tr');
      assert.ok(tr.classList.has('record-row-saved'));
      assert.ok(h.f.d.activeElement.closest('tr') === tr);
    });
  });

  test(`${name}: a cancelled confirmation sends nothing and keeps the modal open`, async () => {
    const h = harness(screen, { dialogResult: { isConfirmed: false } }); await h.withApp(async () => {
      h.button(ID1, 'edit').dispatch('click'); await ticks();
      h.f.form.dispatch('submit'); await ticks(12);
      assert.equal(h.calls.some(c => c.startsWith('PUT')), false);
      assert.equal(h.isOpen(), true);
    });
  });

  test(`${name}: a rejected save keeps the modal open with an inline message and a SweetAlert2 error`, async () => {
    const h = harness(screen, { responses: {} }); await h.withApp(async () => {
      h.button(ID2, 'new').dispatch('click'); await ticks();
      const fetchBefore = globalThis.fetch;
      globalThis.fetch = async (url, options = {}) => options.method === 'POST' ? { ok: false, status: 400, json: async () => ({ code: 'X' }) } : fetchBefore(url, options);
      screen.edit(h.f.form);
      h.f.form.dispatch('submit'); await ticks(12);
      assert.equal(h.isOpen(), true);
      assert.ok(h.f.modalFeedback.textContent.length > 0);
      assert.ok(h.fired.some(o => o.icon === 'error'));
    });
  });
}
