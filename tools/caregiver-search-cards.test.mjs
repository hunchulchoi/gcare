import test from 'node:test';
import assert from 'node:assert/strict';
import { registerCaregiverSearch } from '../src/main/frontend/caregiver-search.js';
import { realTableCore } from './real-table-core.mjs';

const tick = () => new Promise(resolve => setImmediate(resolve));

function node() {
  const n = {
    dataset: {}, children: [], attrs: {}, listeners: new Map(), className: '', textContent: '', disabled: false, value: '', hidden: false, isConnected: true,
    append(...items) { n.children.push(...items); }, replaceChildren(...items) { n.children = items; },
    setAttribute(name, value) { n.attrs[name] = value; }, addEventListener(name, handler) { n.listeners.set(name, handler); },
    removeEventListener(name) { n.listeners.delete(name); }, focus() {}, querySelectorAll: () => [], replaceWith() {},
  };
  return n;
}

function fixture() {
  const control = (value = '') => Object.assign(node(), { value, options: [], selectedOptions: [], setCustomValidity() {} });
  const sortSelect = control('publishedAt,desc');
  sortSelect.options = ['publishedAt,desc', 'rating,desc', 'hourlyRate,asc', 'hourlyRate,desc', 'availability,desc'].map(v => Object.assign(node(), { value: v }));
  const elements = {
    q: control(), regionCode: control(), careType: control(), qualification: control(), ageBand: control(), maxHourlyRate: control(),
    careStartAt: control(), careEndAt: control(), demandSnapshotId: control(), size: control('12'), sortKey: sortSelect,
    declaredAvailable: { checked: false }, favoriteOnly: { checked: false },
  };
  const form = Object.assign(node(), { elements, reportValidity: () => true });
  const list = node();
  const hooks = {
    '[data-search-filters]': form, '[data-caregiver-cards]': list, '[data-table-status]': node(), '[data-table-retry]': node(), '[data-table-prev]': node(),
    '[data-table-next]': node(), '[data-table-page]': node(), '[data-sort-basis]': node(), '[data-slot-status]': node(), '[data-feedback]': node(),
    '[data-detail]': Object.assign(node(), { classList: { add() {}, remove() {} }, remove() {}, querySelector: () => null }), '[data-detail-title]': node(), '[data-detail-actions]': node(), '[data-detail-status]': node(), '[data-detail-list]': node(), '[data-table-search]': node(),
  };
  const root = node();
  root.dataset = { apiUrl: '/gcare/api/caregivers', profileUrl: '/gcare/api/caregivers', matchUrl: '/gcare/api/match-requests', demandsUrl: '/gcare/api/care-demands', favoritesUrl: '/gcare/api/user/favorite-caregivers', loginUrl: '/gcare/login' };
  root.querySelector = selector => hooks[selector];
  const view = { TableCore: realTableCore(), location: { assign() {}, reload() {} } };
  const doc = { defaultView: view, body: { classList: { add() {}, remove() {} }, children: [], append() {} }, createElement: () => node(), querySelector: selector => (selector === '[data-caregiver-search]' ? root : null) };
  return { doc, root, form, list, hooks, sortSelect };
}
const item = (n, over = {}) => ({ caregiverId: `demo-cg-0${n}`, displayLabel: `김○○ 돌보미`, publishedAt: n, fields: { regionCodes: ['SEOUL-GN'] },
  approval: { validUntil: null }, availability: 'NOT_REQUESTED', favorite: false, satisfaction: { average: null, count: 0, insufficient: true }, ...over });
const result = (items, over = {}) => ({ ok: true, status: 200, json: async () => ({ items, total: items.length, page: 0, size: 12, filterableFields: [], sortableFields: ['publishedAt', 'rating', 'availability'], ...over }) });
async function withFetch(handler, work) {
  const old = globalThis.fetch;
  const calls = [];
  globalThis.fetch = async (url, options = {}) => { calls.push(url); return handler(url, options); };
  try { await work(calls); } finally { globalThis.fetch = old; }
}
const text = n => [n.textContent, ...n.children.map(text)].join(' ');

test('results render as cards with display labels and keep the server query', async () => {
  const f = fixture();
  await withFetch(async url => (url.includes('/care-demands') ? { ok: true, status: 200, json: async () => [] } : result([item(1), item(2)])), async calls => {
    const release = registerCaregiverSearch(f.doc, { fire: async () => ({ isConfirmed: false }) });
    await tick(); await tick();
    const query = new URL(calls.find(url => url.startsWith('/gcare/api/caregivers?')), 'http://x').searchParams;
    assert.equal(query.get('sort'), 'publishedAt,desc');
    assert.equal(query.get('size'), '12');
    assert.equal(f.list.children.length, 2);
    assert.equal(f.list.attrs['aria-busy'], 'false');
    assert.doesNotMatch(text(f.list), /demo-cg-0/);
    assert.match(text(f.list), /김○○ 돌보미/);
    release();
  });
});

test('changing the sort select refetches at once with the chosen sort', async () => {
  const f = fixture();
  await withFetch(async url => (url.includes('/care-demands') ? { ok: true, status: 200, json: async () => [] } : result([item(1)])), async calls => {
    const release = registerCaregiverSearch(f.doc, { fire: async () => ({ isConfirmed: false }) });
    await tick(); await tick();
    f.sortSelect.value = 'rating,desc';
    f.form.listeners.get('change')({ target: f.sortSelect });
    await tick(); await tick();
    const last = new URL(calls.filter(url => url.startsWith('/gcare/api/caregivers?')).at(-1), 'http://x').searchParams;
    assert.equal(last.get('sort'), 'rating,desc');
    assert.equal(last.get('page'), '0');
    release();
  });
});

test('an empty result offers a filter reset that clears the conditions and refetches', async () => {
  const f = fixture();
  f.form.elements.q.value = 'nobody';
  await withFetch(async url => (url.includes('/care-demands') ? { ok: true, status: 200, json: async () => [] } : result([])), async calls => {
    const release = registerCaregiverSearch(f.doc, { fire: async () => ({ isConfirmed: false }) });
    await tick(); await tick();
    const message = f.list.children[0];
    assert.equal(message.className, 'caregiver-cards-message');
    const reset = message.children.find(child => child.dataset.resetFilters !== undefined);
    assert.equal(reset.textContent, '조건 초기화');
    f.root.listeners.get('click')({ target: { closest: selector => (selector === '[data-reset-filters]' ? reset : null) } });
    await tick(); await tick();
    assert.equal(f.form.elements.q.value, '');
    assert.equal(new URL(calls.filter(url => url.startsWith('/gcare/api/caregivers?')).at(-1), 'http://x').searchParams.has('q'), false);
    release();
  });
});

test('a failed list shows an error with a retry button instead of cards', async () => {
  const f = fixture();
  await withFetch(async url => (url.includes('/care-demands') ? { ok: true, status: 200, json: async () => [] } : { ok: false, status: 500, json: async () => ({}) }), async () => {
    const release = registerCaregiverSearch(f.doc, { fire: async () => ({ isConfirmed: false }) });
    await tick(); await tick();
    const message = f.list.children[0];
    assert.match(text(message), /불러오지 못했습니다/);
    assert.ok(message.children.some(child => child.dataset.tableRetry !== undefined && child.textContent === '다시 조회'));
    release();
  });
});
