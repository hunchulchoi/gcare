import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';

const templatesDir = new URL('../src/main/webapp/WEB-INF/templates/', import.meta.url).pathname;
const read = path => readFileSync(path, 'utf8');
const app = read(new URL('../src/main/frontend/app.js', import.meta.url).pathname);

function templates(dir = templatesDir) {
  return readdirSync(dir).flatMap(name => {
    const path = join(dir, name);
    return statSync(path).isDirectory() ? templates(path) : name.endsWith('.html') ? [path] : [];
  });
}

test('no template carries an inline script with code (CSP script-src has no unsafe-inline)', () => {
  const offenders = [];
  for (const path of templates()) {
    const html = read(path);
    for (const match of html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)) {
      const [, attrs, code] = match;
      const external = /\bsrc\s*=/.test(attrs);
      const dataBlock = /type\s*=\s*["'](application\/json|application\/ld\+json)["']/.test(attrs);
      if (!external && !dataBlock) offenders.push(path);
      if (external && code.trim()) offenders.push(`${path} (external script with body)`);
    }
    assert.doesNotMatch(html, /\son[a-z]+\s*=\s*["']/i, `${path} has an inline event handler attribute`);
  }
  assert.deepEqual(offenders, []);
});

const pages = [
  { template: 'activity-reports', fn: 'registerActivityReports', hook: 'data-activity-reports' },
  { template: 'admin-member-directory', fn: 'registerAdminMemberDirectory', hook: 'data-admin-directory' },
  { template: 'admin-statistics', fn: 'registerAdminStatistics', hook: 'data-admin-statistics' },
  { template: 'admin-match-requests', fn: 'registerAdminMatchRequests', hook: 'data-admin-match-requests' },
  { template: 'admin-voucher-eligible-users', fn: 'registerAdminVoucherEligibleUsers', hook: 'data-admin-voucher-eligible' },
  { template: 'admin-review-expiries', fn: 'registerAdminReviewExpiries', hook: 'data-admin-review-expiries' },
  { template: 'voucher-amount-rules', fn: 'registerVoucherAmountRules', hook: 'data-voucher-amount-rules' },
  { template: 'satisfaction-reviews', fn: 'registerSatisfactionReviews', hook: 'data-satisfaction-reviews' },
  { template: 'voucher-claims', fn: 'registerVoucherClaims', hook: 'data-voucher-claims' },
];

// Generic recording DOM: every listener added through any element is tracked so cleanup can be verified as a net zero.
function fakeDom(hook) {
  const live = new Set();
  const ids = new WeakMap();
  let next = 0;
  const id = object => { if (!ids.has(object)) ids.set(object, ++next); return ids.get(object); };
  const make = () => {
    const node = {
      dataset: {}, children: [], textContent: '', value: '', disabled: false, hidden: false, isConnected: true, className: '', files: [], attrs: {},
      classList: { add() {}, remove() {}, toggle() {} },
      append(...items) { node.children.push(...items); }, remove() {}, replaceChildren(...items) { node.children = items; },
      setAttribute(name, value) { node.attrs[name] = value; }, removeAttribute() {}, getAttribute: name => node.attrs[name] ?? null,
      addEventListener(name, handler) { live.add(`${id(node)}:${name}:${id(handler)}`); },
      removeEventListener(name, handler) { live.delete(`${id(node)}:${name}:${id(handler)}`); },
      querySelector: () => make(), querySelectorAll: () => [], closest: () => null, focus() {}, reset() {}, reportValidity: () => true, setCustomValidity() {},
    };
    const named = target => new Proxy(target, { get: (object, key) => (key in object || typeof key !== 'string' || key === 'then' ? object[key] : (object[key] = make())) });
    node.elements = named({});
    return named(node); // forms expose named controls as properties too (form.status)
  };
  const root = make();
  root.dataset = { apiUrl: '/gcare/api/x', listUrl: '/gcare/api/x', reportBaseUrl: '/gcare/api/x', reviewBaseUrl: '/gcare/api/x', uploadUrl: '/gcare/api/x/uploads', loginUrl: '/gcare/login', code: 'C1', source: 'PROFILE_WORKING' };
  // Each hook lookup returns one stable element so listener registration and removal hit the same node.
  const cache = new Map();
  root.querySelector = selector => { if (!cache.has(selector)) cache.set(selector, make()); return cache.get(selector); };
  const stubCore = {
    getCoreRowModel: () => () => ({ rows: [] }),
    createTable(options) {
      const table = { options, setOptions(update) { table.options = update(table.options); }, getRowModel: () => ({ rows: [] }), getAllLeafColumns: () => [], getHeaderGroups: () => [], getState: () => ({}) };
      return table;
    },
  };
  const view = { TableCore: stubCore, location: { assign() {}, reload() {} } };
  const doc = {
    defaultView: view, body: { children: [], classList: { add() {}, remove() {} }, append() {} }, createElement: () => make(), addEventListener() {}, removeEventListener() {},
    querySelector: selector => (selector === `[${hook}]` ? root : selector.includes('csrf-token') ? { content: 't' } : selector.includes('csrf-header') ? { content: 'X-CSRF-TOKEN' } : null),
  };
  return { doc, live };
}
const swal = { fire: async () => ({ isConfirmed: false }), mixin() { return { fire: async () => ({ isConfirmed: false }), getPopup: () => null, close() {} }; } };

for (const page of pages) {
  test(`${page.template}: template hands the page to a registered module`, () => {
    const html = read(`${templatesDir}${page.template}.html`);
    assert.doesNotMatch(html, /<script(?![^>]*\bsrc=)[^>]*>/, 'inline script must live in the module');
    assert.doesNotMatch(html, /data-module-url/, 'module import URL is no longer needed');
    assert.match(html, new RegExp(`<section[^>]*${page.hook}`));
    assert.match(html, /@tanstack\/table-core@8\.21\.3\/build\/umd\/index\.production\.js"[^>]*integrity="sha384-[^"]+"[^>]*crossorigin="anonymous"/);
    assert.match(app, new RegExp(`import \\{ ${page.fn} \\} from './${page.template}\\.js';`));
    assert.match(app, new RegExp(`\\['\\[${page.hook}\\]',${page.fn}\\]`));
  });

  test(`${page.template}: ignores unrelated pages and cleanup aborts requests and removes listeners`, async () => {
    const module = await import(`../src/main/frontend/${page.template}.js`);
    assert.equal(typeof module[page.fn], 'function');
    assert.equal(typeof module[page.fn]({ querySelector: () => null }, swal), 'function');

    const { doc, live } = fakeDom(page.hook);
    const signals = [];
    const old = globalThis.fetch;
    globalThis.fetch = (url, options = {}) => { signals.push(options.signal); return new Promise(() => {}); };
    try {
      const release = module[page.fn](doc, swal);
      assert.equal(typeof release, 'function');
      await new Promise(resolve => setTimeout(resolve, 5));
      assert.ok(live.size > 0, 'the module registers listeners');
      release();
      release();
      assert.ok(signals.every(signal => signal?.aborted === true), 'in-flight requests are aborted by cleanup');
      assert.deepEqual([...live], [], 'cleanup removes every listener it added');
    } finally { globalThis.fetch = old; }
  });
}
