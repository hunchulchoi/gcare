import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { matchListParams, canConfirm, matchErrorMessage, registerMatchRequests, registerCaregiverMatchRequests } from '../src/main/frontend/match-requests.js';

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

// Minimal stand-ins for the DOM and the TanStack core API used by the module.
function stubTableCore() {
  return {
    getCoreRowModel: () => () => null,
    createTable(initial) {
      let options = initial;
      const defs = initial.columns.map(def => ({ id: def.id || def.accessorKey, columnDef: def }));
      const make = def => ({
        id: def.id, columnDef: def.columnDef,
        getCanSort: () => def.columnDef.accessorKey !== undefined && def.columnDef.enableSorting !== false,
        getIsSorted: () => { const sort = options.state.sorting.find(item => item.id === def.id); return sort ? (sort.desc ? 'desc' : 'asc') : false; },
        toggleSorting() {
          options.onStateChange(old => {
            const sort = old.sorting.find(item => item.id === def.id);
            return { ...old, sorting: [{ id: def.id, desc: sort ? !sort.desc : false }] };
          });
        },
      });
      const table = {
        initialState: { sorting: [], pagination: { pageIndex: 0, pageSize: 10 } },
        setOptions(updater) { options = typeof updater === 'function' ? updater(options) : updater; },
        setState(updater) { options.onStateChange(updater); },
        getColumn: id => make(defs.find(def => def.id === id)),
        getAllLeafColumns: () => defs.map(make),
        getRowModel: () => ({ rows: options.data.map(original => ({ id: options.getRowId(original), original })) }),
        getCanPreviousPage: () => options.state.pagination.pageIndex > 0,
        getCanNextPage: () => (options.state.pagination.pageIndex + 1) * options.state.pagination.pageSize < options.rowCount,
        getPageCount: () => Math.ceil(options.rowCount / options.state.pagination.pageSize),
        setPageIndex: index => options.onStateChange(old => ({ ...old, pagination: { ...old.pagination, pageIndex: index } })),
        previousPage: () => table.setPageIndex(options.state.pagination.pageIndex - 1),
        nextPage: () => table.setPageIndex(options.state.pagination.pageIndex + 1),
      };
      return table;
    },
  };
}

function fixture(side) {
  let focused;
  const element = () => {
    const node = {
      dataset: {}, children: [], textContent: '', disabled: false, hidden: false, isConnected: true, listeners: new Map(), attrs: {},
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
  root.dataset = { apiUrl: side === 'user' ? '/gcare/api/match-requests' : '/gcare/api/caregiver/match-requests', loginUrl: '/gcare/login' };
  root.querySelector = selector => hooks[selector];
  const redirects = [];
  const view = { TableCore: stubTableCore(), location: { assign: url => redirects.push(url), reload() {} } };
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
    gates[2].resolve(page([row(2, { status: 'APPROVED' })]));
    await tick();
    gates[1].resolve(page([row(1)]));
    await tick();
    assert.deepEqual(f.buttons().map(button => button.dataset.matchAction), ['confirm']);
    assert.match(f.body.children[0].children[1].textContent, /cg-2/);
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
