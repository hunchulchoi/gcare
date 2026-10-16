import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { matchListParams, canConfirm, canConfirmedCancel, reasonError, matchErrorMessage, registerMatchRequests, registerCaregiverMatchRequests, buildNoteForm, noteFromInput, responsePreviews, buildSensitiveDetails } from '../src/main/frontend/match-requests.js';
import { DEMO_NOTICE } from '../src/main/frontend/demo-notification.js';
import { realTableCore } from './real-table-core.mjs';

const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');
const userTemplate = read('../src/main/webapp/WEB-INF/templates/match-requests.html');
const caregiverTemplate = read('../src/main/webapp/WEB-INF/templates/caregiver-match-requests.html');
const app = read('../src/main/frontend/app.js');
const tick = () => new Promise(resolve => setImmediate(resolve));
const deferred = () => { let resolve; const promise = new Promise(done => { resolve = done; }); return { promise, resolve }; };

test('both pages use the registered module, context-path URLs and no blocking browser dialogs', () => {
  for (const [template, marker, api] of [[userTemplate, 'data-match-requests', '/api/match-requests'], [caregiverTemplate, 'data-caregiver-match-requests', '/api/caregiver/match-requests']]) {
    assert.doesNotMatch(template, /<script(?![^>]*\bsrc=)[^>]*>/, 'inline script must move to the module');
    assert.doesNotMatch(template, /\balert\(|\bconfirm\(|hx-confirm|bootstrap/);
    assert.match(template, new RegExp(`<section th:if="\\$\\{unavailableMessage == null\\}" ${marker}`));
    assert.ok(template.includes(`data-api-url=@{${api}}`));
    assert.ok(template.includes('data-login-url=@{/login}'));
    assert.match(template, /@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js/);
    for (const control of ['name="q"', 'name="status"', 'name="from"', 'name="to"', 'name="size"', 'data-table-retry', 'data-table-status', 'data-table-feedback', 'aria-sort="descending"']) {
      assert.ok(template.includes(control), `${marker} missing ${control}`);
    }
    for (const label of ['for="match-query"', 'for="match-status"', 'for="match-from"', 'for="match-to"']) assert.ok(template.includes(label));
    assert.doesNotMatch(template, /아직 제공하지 않습니다/);
  }
  assert.match(app, /import \{ registerMatchRequests, registerCaregiverMatchRequests \} from '\.\/match-requests\.js';/);
  assert.match(app, /\['\[data-match-requests\]',registerMatchRequests\]/);
  assert.match(app, /\['\[data-caregiver-match-requests\]',registerCaregiverMatchRequests\]/);
});

test('list query carries status, care-period range, search, sort and page', () => {
  const params = matchListParams({ q: ' cg-1 ', status: 'APPROVED', from: '2026-10-01', to: '2026-10-02', sorting: [{ id: 'careStartAt', desc: false }], pageIndex: 2, pageSize: 50 });
  assert.equal(params.get('q'), 'cg-1');
  assert.equal(params.get('status'), 'APPROVED');
  assert.equal(params.get('from'), String(new Date(2026, 9, 1).getTime()));
  assert.equal(params.get('to'), String(new Date(2026, 9, 3).getTime()), 'end date is inclusive in local time');
  assert.equal(params.get('sort'), 'careStartAt,asc');
  assert.equal(params.get('page'), '2');
  assert.equal(params.get('size'), '50');
  const empty = matchListParams({ q: '', status: '', from: '', to: '', sorting: [{ id: 'createdAt', desc: true }], pageIndex: 0, pageSize: 20 });
  for (const key of ['q', 'status', 'from', 'to']) assert.equal(empty.has(key), false);
  assert.equal(empty.get('sort'), 'createdAt,desc');
});

test('confirm is offered only while open and the own side has not confirmed', () => {
  const row = (status, userConfirmed, caregiverConfirmed) => ({ status, userConfirmed, caregiverConfirmed });
  assert.equal(canConfirm(row('REQUESTED', false, false), 'user'), true);
  assert.equal(canConfirm(row('APPROVED', false, true), 'user'), true);
  assert.equal(canConfirm(row('APPROVED', true, false), 'user'), false);
  assert.equal(canConfirm(row('APPROVED', true, false), 'caregiver'), true);
  assert.equal(canConfirm(row('CONFIRMED', true, true), 'caregiver'), false);
  assert.equal(canConfirm(row('CANCELLED', false, false), 'user'), false);
  assert.equal(canConfirm({ status: 'REQUESTED' }, 'user'), false, 'unknown flags never offer the action');
});

test('server error codes map to Korean messages', () => {
  assert.match(matchErrorMessage(409, 'MATCH_SCHEDULE_CONFLICT'), /겹/);
  assert.match(matchErrorMessage(409, 'MATCH_ALREADY_CONFIRMED'), /이미 확정/);
  assert.match(matchErrorMessage(409, 'MATCH_NOT_CONFIRMABLE'), /확정할 수 없/);
  assert.match(matchErrorMessage(409, 'UNKNOWN'), /현재 처리할 수 없는/);
  assert.match(matchErrorMessage(400, 'INVALID_MATCH_FILTER'), /조회 조건/);
  assert.match(matchErrorMessage(403), /권한/);
  assert.match(matchErrorMessage(503), /다시/);
  assert.match(matchErrorMessage(409, '__proto__'), /현재 처리할 수 없는/);
});

test('registration ignores unrelated pages', () => {
  assert.equal(typeof registerMatchRequests({ querySelector: () => null }, {}), 'function');
  assert.equal(typeof registerCaregiverMatchRequests({ querySelector: () => null }, {}), 'function');
});

function fixture(side) {
  let focused;
  const element = () => {
    const node = {
      dataset: {}, style: {}, children: [], textContent: '', disabled: false, hidden: false, isConnected: true, listeners: new Map(), attrs: {},
      append(...items) { node.children.push(...items); },
      replaceChildren(...items) { node.children = items; },
      setAttribute(name, value) { node.attrs[name] = value; },
      addEventListener(name, handler) { node.listeners.set(name, handler); },
      removeEventListener(name) { node.listeners.delete(name); },
      focus() { focused = node; },
      querySelectorAll: () => [],
    };
    return node;
  };
  const buttons = () => body.children.flatMap(tr => tr.children.flatMap(td => td.children.filter(child => child.type === 'button')));
  const body = element();
  const head = element();
  const table = element();
  table.querySelector = selector => (selector === 'tbody' ? body : head);
  table.querySelectorAll = () => [];
  body.querySelectorAll = () => buttons();
  const form = element();
  form.elements = {
    q: { name: 'q', value: '' }, status: { name: 'status', value: '' }, from: { name: 'from', value: '' },
    to: { name: 'to', value: '', setCustomValidity() {} }, size: { name: 'size', value: '20', disabled: false },
  };
  form.reportValidity = () => true;
  const hooks = {
    '[data-table-status]': element(), '[data-table-feedback]': element(), '[data-table-retry]': element(), '[data-table-filters]': form,
    '[data-match-table]': table, '[data-table-prev]': element(), '[data-table-next]': element(), '[data-table-page]': element(), '[data-table-search]': element(),
  };
  const root = element();
  root.dataset = { apiUrl: side === 'user' ? '/gcare/api/match-requests' : '/gcare/api/caregiver/match-requests', loginUrl: '/gcare/login',
    notesUrl: side === 'user' ? '/gcare/user/match-requests' : '/gcare/caregiver/match-requests' };
  root.querySelector = selector => hooks[selector];
  const redirects = [];
  const view = { TableCore: realTableCore(), location: { assign: url => redirects.push(url), reload() {} } };
  const doc = {
    defaultView: view, createElement: () => element(),
    querySelector: selector => (selector === (side === 'user' ? '[data-match-requests]' : '[data-caregiver-match-requests]') ? root
      : selector.includes('csrf-token') ? { content: 'token-1' } : selector.includes('csrf-header') ? { content: 'X-CSRF-TOKEN' } : null),
  };
  const click = node => {
    const closest = selector => {
      if (selector === '[data-match-action]') return node.dataset.matchAction ? node : null;
      if (selector === '[data-sort]') return node.dataset.sort ? node : null;
      return null;
    };
    root.listeners.get('click')({ target: { closest } });
  };
  return { doc, root, form, body, hooks, buttons, click, redirects, focused: () => focused, view };
}

const id = n => `00000000-0000-4000-8000-00000000000${n}`;
const row = (n, over = {}) => ({
  matchRequestId: id(n), demandSnapshotId: id(8), demandId: id(9), caregiverId: `cg-${n}`, status: 'REQUESTED',
  careStartAt: 1000, careEndAt: 2000, createdAt: 3000, updatedAt: 3000, cancelCause: null,
  userConfirmed: false, caregiverConfirmed: false, max: 3, activeCount: 1, remainingSlots: 2, ...over,
});
const page = (items, over = {}) => ({ ok: true, status: 200, json: async () => ({ items, total: items.length, page: 0, size: 20, ...over }) });
const reply = (status, body) => ({ ok: status >= 200 && status < 300, status, json: async () => body });
async function withFetch(handler, work) {
  const old = globalThis.fetch;
  const calls = [];
  globalThis.fetch = (url, options = {}) => { calls.push({ url, options }); return handler(url, options, calls); };
  try { await work(calls); } finally { globalThis.fetch = old; }
}
const dialogOf = (outcomes, fired = []) => ({ fire: async options => { fired.push(options); return { isConfirmed: outcomes.shift() === true }; } });

test('user list loads with default sort, shows confirm only where allowed, and confirms through SweetAlert then POST with CSRF', async () => {
  const f = fixture('user');
  const fired = [];
  let list = [row(1), row(2, { status: 'APPROVED', userConfirmed: true }), row(3, { status: 'CANCELLED' })];
  await withFetch(async (url, options) => {
    if (options.method === 'POST') {
      list = [row(1, { userConfirmed: true }), list[1], list[2]];
      return reply(200, { ...row(1, { userConfirmed: true }) });
    }
    return page(list);
  }, async calls => {
    const release = registerMatchRequests(f.doc, dialogOf([true], fired));
    await tick();
    const first = new URL(calls[0].url, 'http://x');
    assert.equal(first.pathname, '/gcare/api/match-requests');
    assert.equal(first.searchParams.get('sort'), 'createdAt,desc');
    assert.equal(first.searchParams.get('page'), '0');
    assert.equal(first.searchParams.get('size'), '20');
    assert.equal(calls[0].options.headers['X-CSRF-TOKEN'], undefined, 'user list GET needs no CSRF header');
    const labels = f.buttons().map(button => `${button.dataset.id.slice(-1)}:${button.dataset.matchAction}`);
    assert.deepEqual(labels, ['1:cancel', '1:confirm'], 'approved row already confirmed by the user and cancelled row have no actions');
    f.click(f.buttons()[1]);
    await tick(); await tick(); await tick();
    assert.equal(fired.length, 1);
    assert.equal(fired[0].showCancelButton, true);
    const write = calls.find(call => call.options.method === 'POST');
    assert.equal(write.url, `/gcare/api/match-requests/${id(1)}/confirm`);
    assert.equal(write.options.headers['X-CSRF-TOKEN'], 'token-1');
    assert.equal(calls.filter(call => !call.options.method).length, 2, 'the table is re-fetched after success');
    assert.deepEqual(f.buttons().map(button => button.dataset.matchAction), ['cancel']);
    assert.match(f.hooks['[data-table-feedback]'].textContent, /확정했습니다/);
    assert.equal(f.focused(), f.hooks['[data-table-feedback]']);
    release();
  });
});

test('cancelling the confirmation dialog sends nothing and returns focus to the button', async () => {
  const f = fixture('user');
  await withFetch(async () => page([row(1)]), async calls => {
    const release = registerMatchRequests(f.doc, dialogOf([false]));
    await tick();
    const button = f.buttons()[1];
    f.click(button);
    await tick(); await tick();
    assert.equal(calls.filter(call => call.options.method === 'POST').length, 0);
    assert.equal(f.focused(), button);
    release();
  });
});

test('server conflict codes are shown in Korean and the list is refreshed', async () => {
  for (const [code, pattern] of [['MATCH_SCHEDULE_CONFLICT', /겹/], ['MATCH_ALREADY_CONFIRMED', /이미 확정/], ['MATCH_NOT_CONFIRMABLE', /확정할 수 없/]]) {
    const f = fixture('caregiver');
    await withFetch(async (url, options) => (options.method === 'POST' ? reply(409, { code }) : page([row(1, { status: 'APPROVED' })])), async calls => {
      const release = registerCaregiverMatchRequests(f.doc, dialogOf([true]));
      await tick();
      assert.equal(calls[0].options.headers['X-CSRF-TOKEN'], 'token-1', 'caregiver list GET carries the CSRF header');
      f.click(f.buttons().find(button => button.dataset.matchAction === 'confirm'));
      await tick(); await tick(); await tick();
      assert.match(f.hooks['[data-table-feedback]'].textContent, pattern);
      assert.equal(calls.filter(call => !call.options.method).length, 2);
      assert.equal(f.hooks['[data-table-feedback]'].textContent.includes(code), false);
      release();
    });
  }
});

test('caregiver rows expose approve and decline for requests and confirm for approved ones', async () => {
  const f = fixture('caregiver');
  await withFetch(async () => page([row(1), row(2, { status: 'APPROVED' }), row(3, { status: 'APPROVED', caregiverConfirmed: true })]), async () => {
    const release = registerCaregiverMatchRequests(f.doc, dialogOf([]));
    await tick();
    assert.deepEqual(f.buttons().map(button => `${button.dataset.id.slice(-1)}:${button.dataset.matchAction}`), ['1:approve', '1:decline', '1:confirm', '2:confirm']);
    release();
  });
});

test('search is debounced, filters refetch at once, and a late older response cannot overwrite the newest', async () => {
  const f = fixture('user');
  const gates = [];
  await withFetch(() => { const gate = deferred(); gates.push(gate); return gate.promise; }, async calls => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    assert.equal(calls.length, 1);
    f.form.elements.q.value = 'cg-';
    f.form.listeners.get('input')({ target: f.form.elements.q });
    f.form.listeners.get('input')({ target: f.form.elements.q });
    await tick();
    assert.equal(calls.length, 1, 'typing alone does not fetch');
    await new Promise(resolve => setTimeout(resolve, 380));
    assert.equal(calls.length, 2, 'one debounced fetch');
    assert.equal(new URL(calls[1].url, 'http://x').searchParams.get('q'), 'cg-');
    f.form.elements.status.value = 'APPROVED';
    f.form.listeners.get('change')({ target: f.form.elements.status });
    assert.equal(calls.length, 3, 'status change fetches immediately');
    assert.equal(new URL(calls[2].url, 'http://x').searchParams.get('status'), 'APPROVED');
    assert.equal(calls[1].options.signal.aborted, true, 'the superseded request is aborted');
    gates[2].resolve(page([row(2, { status: 'APPROVED', displayLabel: '김○○ 돌보미' })]));
    await tick();
    gates[1].resolve(page([row(1)]));
    await tick();
    assert.deepEqual(f.buttons().map(button => button.dataset.matchAction), ['confirm']);
    assert.match(f.body.children[0].children[1].textContent, /김○○ 돌보미/);
    release();
  });
});

test('failed list shows an error state that retry recovers from, and an expired session redirects', async () => {
  const f = fixture('user');
  let fail = true;
  await withFetch(async () => (fail ? reply(503, {}) : page([row(1)])), async () => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    assert.match(f.hooks['[data-table-status]'].textContent, /다시/);
    assert.match(f.body.children[0].children[0].textContent, /불러오지 못했습니다/);
    fail = false;
    f.hooks['[data-table-retry]'].disabled = false;
    f.root.listeners.get('click')({ target: { closest: selector => (selector === '[data-table-retry]' ? {} : null) } });
    await tick();
    assert.equal(f.buttons().length > 0, true);
    release();
  });
  const expired = fixture('user');
  await withFetch(async () => reply(401, {}), async () => {
    const release = registerMatchRequests(expired.doc, dialogOf([]));
    await tick();
    assert.deepEqual(expired.redirects, ['/gcare/login']);
    release();
  });
});

test('cleanup aborts the request and removes listeners; repeated cleanup is harmless', async () => {
  const f = fixture('user');
  await withFetch(() => new Promise(() => {}), async calls => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    release(); release();
    assert.equal(calls[0].options.signal.aborted, true);
    assert.equal(f.root.listeners.has('click'), false);
    assert.equal(f.form.listeners.has('submit'), false);
    assert.equal(f.form.listeners.has('input'), false);
    assert.equal(f.form.listeners.has('change'), false);
  });
});

// ---- ICARE-58 checkpoint 2: optional memo on transitions; ICARE-42: demo notification previews ----
const find = (node, predicate) => {
  if (predicate(node)) return node;
  for (const child of node.children || []) { const hit = find(child, predicate); if (hit) return hit; }
  return null;
};
/** A SweetAlert stand-in that fills the memo form from the dialog content, runs preConfirm like the real library, and records every call. */
function memoDialog(memo, fired = [], messages = []) {
  return {
    showValidationMessage: message => messages.push(message),
    fire: async options => {
      fired.push(options);
      if (!options.preConfirm) return { isConfirmed: true };
      const textarea = find(options.html, node => node.name === 'body');
      if (memo?.body !== undefined) textarea.value = memo.body;
      if (memo?.internal) find(options.html, node => node.value === 'INTERNAL').checked = true;
      const value = await options.preConfirm();
      return value === false ? { isConfirmed: false } : { isConfirmed: true, value };
    },
  };
}
const doc = { createElement: () => ({ style: {}, children: [], append(...items) { this.children.push(...items); }, setAttribute() {} }) };

test('memo form uses text nodes only, defaults to public, and warns not to write personal data', () => {
  const form = buildNoteForm(doc, 'm');
  assert.equal(form.read().visibility, 'PUBLIC');
  const radios = []; const collect = node => { if (node.type === 'radio') radios.push(node); (node.children || []).forEach(collect); };
  collect(form.element);
  assert.deepEqual(radios.map(radio => radio.value), ['PUBLIC', 'INTERNAL']);
  const labels = []; const texts = node => { if (node.textContent) labels.push(node.textContent); (node.children || []).forEach(texts); };
  texts(form.element);
  assert.ok(labels.includes('당사자·관리자 공개'));
  assert.ok(labels.some(text => text.startsWith('관리자 전용(내부)')));
  assert.ok(labels.some(text => /연락처·상세주소/.test(text) && /적지 마세요/.test(text)));
  assert.equal(JSON.stringify(Object.keys(form.element)).includes('innerHTML'), false);
});

test('empty memo means no note, invalid memo is rejected, sensitive-looking text is not blocked', () => {
  assert.deepEqual(noteFromInput({ body: '  ', visibility: 'PUBLIC' }), { note: null });
  assert.deepEqual(noteFromInput({ body: '010-0000-0000 상세주소', visibility: 'INTERNAL' }), { note: { body: '010-0000-0000 상세주소', visibility: 'INTERNAL' } });
  assert.ok(noteFromInput({ body: 'a\u0007', visibility: 'PUBLIC' }).error);
  assert.ok(noteFromInput({ body: 'x'.repeat(2001), visibility: 'PUBLIC' }).error);
  assert.ok(noteFromInput({ body: 'x', visibility: 'SECRET' }).error);
});

test('previews of a response are limited to well-formed objects', () => {
  assert.deepEqual(responsePreviews({}), []);
  assert.deepEqual(responsePreviews({ notificationPreviews: 'x' }), []);
  assert.equal(responsePreviews({ notificationPreviews: [null, 3, { title: 1 }, { title: 'a' }, { title: 'b' }, { title: 'c' }] }).length, 2);
});

test('rows link to the request work-note page and keep the link when no action is available', async () => {
  const f = fixture('user');
  await withFetch(async () => page([row(1, { status: 'CANCELLED' })]), async () => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    const links = f.body.children.flatMap(tr => tr.children.flatMap(td => td.children.filter(child => child.href)));
    assert.equal(links.length, 1);
    assert.equal(links[0].href, `/gcare/user/match-requests/${id(1)}/work-notes`);
    assert.equal(links[0].textContent, '업무 기록');
    release();
  });
});

test('a memo is sent as JSON with the transition and a response preview opens the demo dialog afterwards', async () => {
  const f = fixture('caregiver');
  const fired = [];
  const preview = { demo: true, title: '[데모] 돌보미 수락', body: '<b>본문</b>', values: { eventKind: 'MATCH_APPROVED' } };
  let list = [row(1)];
  await withFetch(async (url, options) => {
    if (options.method === 'POST') { list = [row(1, { status: 'APPROVED' })]; return reply(200, { ...row(1, { status: 'APPROVED' }), notificationPreviews: [preview] }); }
    return page(list);
  }, async calls => {
    const release = registerCaregiverMatchRequests(f.doc, memoDialog({ body: '일정 확인했습니다', internal: true }, fired));
    await tick();
    f.click(f.buttons().find(button => button.dataset.matchAction === 'approve'));
    for (let i = 0; i < 6; i++) await tick();
    const write = calls.find(call => call.options.method === 'POST');
    assert.equal(write.url, `/gcare/api/caregiver/match-requests/${id(1)}/approve`);
    assert.deepEqual(JSON.parse(write.options.body), { note: { body: '일정 확인했습니다', visibility: 'INTERNAL' } });
    assert.equal(write.options.headers['Content-Type'], 'application/json');
    assert.equal(write.options.headers['X-CSRF-TOKEN'], 'token-1');
    assert.equal(fired.length, 2, 'confirmation dialog, then the demo notification dialog');
    assert.equal(fired[1].title, DEMO_NOTICE);
    const shown = []; const gather = node => { if (node.textContent) shown.push(node.textContent); (node.children || []).forEach(gather); };
    gather(fired[1].html);
    assert.ok(shown.includes('[데모] 돌보미 수락'));
    assert.ok(shown.includes('<b>본문</b>'), 'preview text stays literal');
    assert.match(f.hooks['[data-table-feedback]'].textContent, /승인했습니다/);
    release();
  });
});

test('without a memo no body or content type is sent, and an invalid memo keeps the dialog open', async () => {
  const f = fixture('user');
  const fired = []; const messages = [];
  await withFetch(async (url, options) => (options.method === 'POST' ? reply(200, row(1, { status: 'CANCELLED' })) : page([row(1)])), async calls => {
    const release = registerMatchRequests(f.doc, memoDialog(null, fired, messages));
    await tick();
    f.click(f.buttons().find(button => button.dataset.matchAction === 'cancel'));
    for (let i = 0; i < 6; i++) await tick();
    const write = calls.find(call => call.options.method === 'POST');
    assert.equal(write.options.body, undefined);
    assert.equal(write.options.headers['Content-Type'], undefined);
    assert.equal(fired.length, 1, 'no preview in the response means no demo dialog');
    release();
  });
  const g = fixture('user');
  await withFetch(async () => page([row(1)]), async calls => {
    const release = registerMatchRequests(g.doc, memoDialog({ body: 'bad\u0007' }, [], messages));
    await tick();
    g.click(g.buttons().find(button => button.dataset.matchAction === 'cancel'));
    for (let i = 0; i < 6; i++) await tick();
    assert.equal(calls.filter(call => call.options.method === 'POST').length, 0);
    assert.equal(messages.length, 1);
    release();
  });
});

test('templates give both lists the work-note link base and the work-note page embeds the MATCH_REQUEST timeline', () => {
  assert.ok(userTemplate.includes('data-notes-url=@{/user/match-requests}'));
  assert.ok(caregiverTemplate.includes('data-notes-url=@{/caregiver/match-requests}'));
  const notes = read('../src/main/webapp/WEB-INF/templates/match-request-work-notes.html');
  assert.match(notes, /timeline\('MATCH_REQUEST',\$\{matchRequestId\}/);
  assert.doesNotMatch(notes, /innerHTML|alert\(|confirm\(/);
});

const textOf = node => (typeof node === 'string' ? node : `${node.textContent ?? ''}${(node.children ?? []).map(textOf).join('')}`);
const details = { matchRequestId: id(1), sensitiveGrantedAt: 5000, addressDetail: '<img src=x onerror=alert(1)> 12 Street',
  children: [{ relation: 'CHILD', birthYearMonth: '2020-05', allergy: 'peanut', medication: null, disabilityDisease: 'none', notes: '<b>call</b>' }] };

test('only confirmed caregiver rows offer detail view; it POSTs with CSRF and shows text-only content with an access notice', async () => {
  const f = fixture('caregiver');
  const fired = [];
  const confirmed = row(1, { status: 'CONFIRMED', userConfirmed: true, caregiverConfirmed: true });
  await withFetch(async (url, options) => (options.method === 'POST' ? reply(200, details) : page([confirmed, row(2), row(3, { status: 'APPROVED', userConfirmed: true })])), async calls => {
    const release = registerCaregiverMatchRequests(f.doc, dialogOf([true], fired));
    await tick();
    const actions = f.buttons().map(button => `${button.dataset.id.slice(-1)}:${button.dataset.matchAction}`);
    assert.deepEqual(actions.filter(a => a.endsWith('details')), ['1:details'], 'only the confirmed row');
    f.click(f.buttons().find(button => button.dataset.matchAction === 'details'));
    for (let i = 0; i < 6; i++) await tick();
    const write = calls.find(call => call.options.method === 'POST');
    assert.equal(write.url, `/gcare/api/caregiver/match-requests/${id(1)}/sensitive-details/views`);
    assert.equal(write.options.headers['X-CSRF-TOKEN'], 'token-1');
    assert.equal(write.options.credentials, 'same-origin');
    assert.equal(fired.length, 1);
    assert.equal(typeof fired[0].html, 'object', 'content is a DOM node, never an HTML string');
    const text = textOf(fired[0].html);
    assert.ok(text.includes('<img src=x onerror=alert(1)> 12 Street'), 'markup in values stays text');
    assert.ok(text.includes('peanut') && text.includes('<b>call</b>'));
    assert.match(text, /보호되는 정보/);
    assert.match(text, /열람 기록/);
    assert.equal(calls.filter(call => !call.options.method).length, 1, 'viewing does not refetch the list');
    release();
  });
});

test('detail view failures show a fixed Korean message without data and 403 locks the page', async () => {
  const f = fixture('caregiver');
  const confirmed = row(1, { status: 'CONFIRMED', userConfirmed: true, caregiverConfirmed: true });
  await withFetch(async (url, options) => (options.method === 'POST' ? reply(503, { code: 'SENSITIVE_DATA_UNAVAILABLE' }) : page([confirmed])), async () => {
    const fired = [];
    const release = registerCaregiverMatchRequests(f.doc, dialogOf([true], fired));
    await tick();
    const button = f.buttons().find(b => b.dataset.matchAction === 'details');
    f.click(button);
    for (let i = 0; i < 6; i++) await tick();
    assert.equal(fired.length, 0);
    assert.match(f.hooks['[data-table-feedback]'].textContent, /상세 정보를 불러올 수 없/);
    release();
  });
  const g = fixture('caregiver');
  await withFetch(async (url, options) => (options.method === 'POST' ? reply(403, {}) : page([confirmed])), async () => {
    const release = registerCaregiverMatchRequests(g.doc, dialogOf([true], []));
    await tick();
    g.click(g.buttons().find(b => b.dataset.matchAction === 'details'));
    for (let i = 0; i < 6; i++) await tick();
    assert.equal(g.buttons().length, 0);
    release();
  });
});

test('buildSensitiveDetails rejects malformed responses', () => {
  const doc = { createElement: () => ({ style: {}, children: [], append(...items) { this.children.push(...items); }, setAttribute() {} }) };
  assert.equal(buildSensitiveDetails(doc, null), null);
  assert.equal(buildSensitiveDetails(doc, { children: 'x' }), null);
  assert.ok(buildSensitiveDetails(doc, details));
});

// ---- ICARE-27: confirmed-match cancellation by a party; ICARE-26: confirmation deadline column ----
function reasonDialog(reason, fired = [], messages = []) {
  return {
    showValidationMessage: message => messages.push(message),
    fire: async options => {
      fired.push(options);
      const field = find(options.html, node => node.name === 'reason');
      if (field && reason !== undefined) field.value = reason;
      const value = await options.preConfirm();
      return value === false ? { isConfirmed: false } : { isConfirmed: true, value };
    },
  };
}
const FUTURE = Date.now() + 86400000;
const confirmedRow = (n, over = {}) => row(n, { status: 'CONFIRMED', userConfirmed: true, caregiverConfirmed: true, careStartAt: FUTURE, careEndAt: FUTURE + 1000, ...over });

test('confirmed cancel is offered for confirmed rows that have not started, on both sides', async () => {
  assert.equal(canConfirmedCancel({ status: 'CONFIRMED', careStartAt: 2000 }, 1000), true);
  assert.equal(canConfirmedCancel({ status: 'CONFIRMED', careStartAt: 1000 }, 1000), false, 'start time reached');
  assert.equal(canConfirmedCancel({ status: 'APPROVED', careStartAt: 2000 }, 1000), false);
  assert.equal(canConfirmedCancel({ status: 'CONFIRMED' }, 1000), false);
  for (const [side, register] of [['user', registerMatchRequests], ['caregiver', registerCaregiverMatchRequests]]) {
    const f = fixture(side);
    await withFetch(async () => page([confirmedRow(1), row(2, { status: 'CONFIRMED', userConfirmed: true, caregiverConfirmed: true })]), async () => {
      const release = register(f.doc, dialogOf([]));
      await tick();
      const cancels = f.buttons().filter(button => button.dataset.matchAction === 'confirmed-cancel');
      assert.deepEqual(cancels.map(button => button.dataset.id), [id(1)], side);
      assert.equal(cancels[0].textContent, '확정 취소');
      release();
    });
  }
});

test('confirmed cancel needs a reason in the dialog, then POSTs JSON with CSRF to the confirmed-cancel path', async () => {
  const f = fixture('user');
  const fired = []; const messages = [];
  let list = [confirmedRow(1)];
  await withFetch(async (url, options) => {
    if (options.method === 'POST') { list = [{ ...list[0], status: 'CANCELLED' }]; return reply(200, { ...list[0] }); }
    return page(list);
  }, async calls => {
    const release = registerMatchRequests(f.doc, reasonDialog('가족 사정', fired, messages));
    await tick();
    f.click(f.buttons().find(button => button.dataset.matchAction === 'confirmed-cancel'));
    for (let i = 0; i < 6; i++) await tick();
    const write = calls.find(call => call.options.method === 'POST');
    assert.equal(write.url, `/gcare/api/match-requests/${id(1)}/confirmed-cancel`);
    assert.deepEqual(JSON.parse(write.options.body), { reason: '가족 사정' });
    assert.equal(write.options.headers['Content-Type'], 'application/json');
    assert.equal(write.options.headers['X-CSRF-TOKEN'], 'token-1');
    assert.equal(fired[0].showCancelButton, true);
    assert.equal(calls.filter(call => !call.options.method).length, 2, 'the table is re-fetched');
    assert.match(f.hooks['[data-table-feedback]'].textContent, /확정된 매칭을 취소했습니다/);
    release();
  });
  const g = fixture('caregiver');
  await withFetch(async () => page([confirmedRow(1)]), async calls => {
    const release = registerCaregiverMatchRequests(g.doc, reasonDialog('   ', [], messages));
    await tick();
    g.click(g.buttons().find(button => button.dataset.matchAction === 'confirmed-cancel'));
    for (let i = 0; i < 6; i++) await tick();
    assert.equal(calls.filter(call => call.options.method === 'POST').length, 0, 'an empty reason sends nothing');
    assert.deepEqual(messages, ['취소 사유를 입력해 주세요.']);
    release();
  });
  assert.equal(reasonError('x'.repeat(501)).includes('500'), true);
  assert.equal(reasonError('사유'), null);
});

test('confirmed cancel failures map to Korean messages', () => {
  assert.match(matchErrorMessage(409, 'MATCH_CANCEL_AFTER_START'), /시작된 뒤/);
  assert.match(matchErrorMessage(409, 'MATCH_VOUCHER_CLAIMED'), /바우처/);
  assert.match(matchErrorMessage(409, 'MATCH_NOT_CONFIRMED_CANCELLABLE'), /확정된 매칭만/);
  assert.match(matchErrorMessage(400, 'INVALID_MATCH_CANCEL'), /취소 사유/);
});

test('the deadline column shows the confirmation deadline only for approved requests', async () => {
  const f = fixture('user');
  await withFetch(async () => page([row(1, { status: 'APPROVED', confirmDeadlineAt: Date.UTC(2026, 9, 20, 14, 59, 59) }), row(2), row(3, { status: 'APPROVED', confirmDeadlineAt: null })]), async () => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    const cells = f.body.children.map(tr => tr.children.map(td => td.textContent));
    assert.match(cells[0][5], /2026/);
    assert.equal(cells[1][5], '-');
    assert.equal(cells[2][5], '-');
    release();
  });
});

const cellsOf = f => f.body.children.map(tr => tr.children);
const flat = node => [node.textContent, ...(node.children || []).map(flat)].join(' ');

test('rows show the masked display label, never the raw member id, and the user sees the caregiver label', async () => {
  const f = fixture('user');
  await withFetch(async () => page([row(1, { displayLabel: '김○○ 돌보미' }), row(2)]), async () => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    const rows = cellsOf(f);
    assert.equal(rows[0][1].textContent, '김○○ 돌보미');
    assert.equal(rows[1][1].textContent, '돌보미', 'a missing label never falls back to the raw id');
    assert.doesNotMatch(f.body.children.map(tr => flat(tr)).join(' '), /cg-\d/);
    for (const button of f.buttons()) assert.doesNotMatch(button.attrs['aria-label'], /cg-\d/);
    assert.match(f.buttons()[0].attrs['aria-label'], /김○○ 돌보미/);
    release();
  });
});

test('the caregiver inbox labels the other party as the user', async () => {
  const f = fixture('caregiver');
  await withFetch(async () => page([row(1, { displayLabel: '박○○ 이용자' }), row(2)]), async () => {
    const release = registerCaregiverMatchRequests(f.doc, dialogOf([]));
    await tick();
    const rows = cellsOf(f);
    assert.equal(rows[0][1].textContent, '박○○ 이용자');
    assert.equal(rows[1][1].textContent, '이용자');
    release();
  });
});

test('the status column shows a badge with a progress list and dates are compact without seconds', async () => {
  const f = fixture('user');
  await withFetch(async () => page([row(1, { status: 'APPROVED', createdAt: Date.UTC(2026, 9, 20, 1, 2, 3) }), row(2, { status: 'CANCELLED', cancelCause: 'CAREGIVER_DECLINED' })]), async () => {
    const release = registerMatchRequests(f.doc, dialogOf([]));
    await tick();
    const rows = cellsOf(f);
    const [badge, steps] = rows[0][4].children;
    assert.equal(badge.className, 'krds-badge bg-light-warning');
    assert.equal(badge.textContent, '승인');
    assert.equal(steps.children.filter(li => li.className.includes('is-current')).length, 1);
    assert.equal(rows[1][4].children[0].textContent, '거절');
    assert.equal(rows[0][0].textContent, '2026-10-20 10:02');
    assert.equal(rows[0][0].className, 'cell-date');
    release();
  });
});

test('templates use short headers, one-line explanations and a disclosure for rule details', () => {
  for (const template of [userTemplate, caregiverTemplate]) {
    const head = template.match(/<thead>.*<\/thead>/s)[0];
    assert.doesNotMatch(head, /식별자|신청 번호|활성 대상|돌봄 시작|돌봄 종료|확정 현황<|잔여 슬롯/);
    assert.match(head, /<th scope="col" aria-sort="descending">신청일시<\/th>/);
    assert.match(template, /<details[^>]*>\s*<summary>자세히 보기<\/summary>/);
    const intro = template.match(/<h1>[^<]*<\/h1>\s*<p>([^<]*)<\/p>/)[1];
    assert.ok(intro.length <= 60, `intro too long (${intro.length}): ${intro}`);
    assert.doesNotMatch(template, /기본 정렬은 신청 시각 내림차순이며 신청 시각·돌봄 시작 열 제목으로/);
  }
  assert.match(userTemplate, /<th scope="col">돌보미<\/th>/);
  assert.match(caregiverTemplate, /<th scope="col">이용자<\/th>/);
  assert.doesNotMatch(userTemplate + caregiverTemplate, /돌보미 식별자/);
});

test('cancelled requests show a dash in the both-sides confirmation column (ICARE-66)', async () => {
  const { confirmationLabel } = await import('../src/main/frontend/match-requests.js');
  assert.equal(confirmationLabel({ status: 'CANCELLED', cancelCause: 'AUTO_CANCEL', userConfirmed: true, caregiverConfirmed: false }), '-');
  assert.equal(confirmationLabel({ status: 'CANCELLED', userConfirmed: true, caregiverConfirmed: true }), '-');
  assert.equal(confirmationLabel({ status: 'APPROVED', userConfirmed: true, caregiverConfirmed: false }), '이용자 확정 / 돌보미 미확정');
});
