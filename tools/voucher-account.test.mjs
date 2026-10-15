import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { registerVoucherAccount } from '../src/main/frontend/voucher-account.js';
import { registerAdminVoucherAccounts } from '../src/main/frontend/admin-voucher-accounts.js';

const read = path => readFileSync(new URL(path, import.meta.url), 'utf8');
const app = read('../src/main/frontend/app.js');

// Recording DOM: handlers stay reachable so a test can fire them, and a leftover handler shows up as a leak after cleanup.
function dom(hook) {
  const live = new Set();
  const ids = new WeakMap();
  let next = 0;
  const id = object => { if (!ids.has(object)) ids.set(object, ++next); return ids.get(object); };
  const nodes = new Map();
  const make = () => {
    const node = {
      dataset: {}, textContent: '', value: '', disabled: false, hidden: false, files: [], attrs: {}, handlers: {},
      setAttribute(name, value) { node.attrs[name] = value; }, removeAttribute() {},
      addEventListener(name, handler) { live.add(`${id(node)}:${name}:${id(handler)}`); node.handlers[name] = handler; },
      removeEventListener(name, handler) { live.delete(`${id(node)}:${name}:${id(handler)}`); delete node.handlers[name]; },
      querySelector: selector => { if (!nodes.has(selector)) nodes.set(selector, make()); return nodes.get(selector); },
      reset() {}, reportValidity: () => true, click() {}, focus() {}, preventDefault() {},
    };
    node.elements = new Proxy({}, { get: (target, key) => (typeof key === 'string' ? (target[key] ??= make()) : undefined) });
    return node;
  };
  const root = make();
  root.dataset = { apiUrl: '/gcare/api/test', loginUrl: '/gcare/login' };
  const view = { location: { assign() {} }, URL: { createObjectURL: () => 'blob:x', revokeObjectURL() {} } };
  const doc = {
    defaultView: view,
    querySelector: selector => (selector === `[${hook}]` ? root : selector.includes('csrf-token') ? { content: 'tok' } : selector.includes('csrf-header') ? { content: 'X-CSRF-TOKEN' } : null),
  };
  return { doc, root, live, node: selector => root.querySelector(selector) };
}
const response = (body, status = 200) => ({ ok: status < 400, status, json: async () => body, blob: async () => ({}), headers: { get: () => null } });
const settle = () => new Promise(resolve => setTimeout(resolve, 10));
const masked = { revision: 0, account: { versionNo: 1, bankCode: '004', maskedAccountNumber: '********6789', maskedHolderName: '홍*동', proof: null, proofReady: false } };

test('templates and app wire the voucher account modules without inline code or blocking dialogs', () => {
  for (const [template, fn, hook, file] of [['voucher-account', 'registerVoucherAccount', 'data-voucher-account', 'voucher-account'],
    ['admin-voucher-accounts', 'registerAdminVoucherAccounts', 'data-admin-voucher-accounts', 'admin-voucher-accounts']]) {
    const html = read(`../src/main/webapp/WEB-INF/templates/${template}.html`);
    assert.doesNotMatch(html, /<script(?![^>]*\bsrc=)[^>]*>/);
    assert.doesNotMatch(html, /\son[a-z]+\s*=\s*["']/i);
    assert.match(html, new RegExp(`<section[^>]*${hook}`));
    assert.match(app, new RegExp(`import \\{ ${fn} \\} from './${file}\\.js';`));
    assert.match(app, new RegExp(`\\['\\[${hook}\\]',${fn}\\]`));
    assert.doesNotMatch(read(`../src/main/frontend/${file}.js`), /\balert\(|\bconfirm\(|hx-confirm|innerHTML/);
  }
});

test('modules ignore unrelated pages', () => {
  assert.equal(typeof registerVoucherAccount({ querySelector: () => null }, {}), 'function');
  assert.equal(typeof registerAdminVoucherAccounts({ querySelector: () => null }), 'function');
});

test('own page shows only masked values and removes every listener on cleanup', async () => {
  const { doc, live, node } = dom('data-voucher-account');
  const old = globalThis.fetch;
  const signals = [];
  globalThis.fetch = async (url, options = {}) => { signals.push(options.signal); return response(masked); };
  try {
    const release = registerVoucherAccount(doc, { fire: async () => ({ isConfirmed: true }) });
    await settle();
    assert.match(node('[data-account-summary]').textContent, /\*{8}6789/);
    assert.match(node('[data-account-summary]').textContent, /홍\*동/);
    assert.ok(live.size > 0);
    release(); release();
    assert.deepEqual([...live], []);
    assert.ok(signals.every(signal => signal.aborted));
  } finally { globalThis.fetch = old; }
});

test('saving needs the dialog confirmation, sends csrf and the read revision, and never keeps the typed number', async () => {
  const { doc, node } = dom('data-voucher-account');
  const calls = [];
  const old = globalThis.fetch;
  globalThis.fetch = async (url, options = {}) => { calls.push({ url, options }); return response(options.method === 'PUT' ? { ...masked, revision: 1 } : masked); };
  let confirmed = false;
  try {
    const release = registerVoucherAccount(doc, { fire: async () => ({ isConfirmed: confirmed }) });
    await settle();
    const form = node('[data-account-form]');
    form.elements.bankCode.value = '004'; form.elements.accountNumber.value = '110-123-456789'; form.elements.holderName.value = '홍길동';
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(calls.filter(call => call.options.method === 'PUT').length, 0, 'cancelled confirmation sends nothing');
    confirmed = true;
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    const put = calls.find(call => call.options.method === 'PUT');
    assert.equal(put.options.headers['X-CSRF-TOKEN'], 'tok');
    assert.equal(JSON.parse(put.options.body).expectedRevision, 0);
    assert.match(put.options.body, /110-123-456789/);
    assert.doesNotMatch(node('[data-account-summary]').textContent, /110/);
    release();
  } finally { globalThis.fetch = old; }
});

test('server error codes become safe messages', async () => {
  const { doc, node } = dom('data-voucher-account');
  const old = globalThis.fetch;
  let first = true;
  globalThis.fetch = async (url, options = {}) => { if (first) { first = false; return response(masked); } return response({ code: 'INVALID_VOUCHER_ACCOUNT_NUMBER' }, 400); };
  try {
    const release = registerVoucherAccount(doc, { fire: async () => ({ isConfirmed: true }) });
    await settle();
    await node('[data-account-form]').handlers.submit({ preventDefault() {} });
    await settle();
    assert.match(node('[data-account-feedback]').textContent, /계좌번호는 숫자 8~20자/);
    release();
  } finally { globalThis.fetch = old; }
});

test('admin view is read only: only GET requests and masked text', async () => {
  const { doc, live, node } = dom('data-admin-voucher-accounts');
  const calls = [];
  const old = globalThis.fetch;
  globalThis.fetch = async (url, options = {}) => { calls.push({ url, options }); return response({ account: { ...masked.account, consentDocVersion: 1, proof: { proofId: 'p', scanStatus: 'CLEAN', image: false } } }); };
  try {
    const release = registerAdminVoucherAccounts(doc);
    const form = node('[data-account-search]');
    form.elements.memberId.value = ' member-1 ';
    await form.handlers.submit({ preventDefault() {} });
    await settle();
    assert.equal(calls[0].url, '/gcare/api/test/member-1');
    assert.ok(calls.every(call => !call.options.method || call.options.method === 'GET'));
    assert.match(node('[data-account-detail]').textContent, /\*{8}6789/);
    assert.equal(node('[data-proof-download]').hidden, false);
    release();
    assert.deepEqual([...live], []);
  } finally { globalThis.fetch = old; }
});
