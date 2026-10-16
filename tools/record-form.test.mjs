import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { registerRecordForm } from '../src/main/frontend/record-form.js';

const tick = () => new Promise(resolve => setImmediate(resolve));
const ticks = async (count = 6) => { for (let i = 0; i < count; i++) await tick(); };
const deferred = () => { let resolve; const promise = new Promise(done => { resolve = done; }); return { promise, resolve }; };

// Minimal DOM stub: only the selector forms used by record-form.js are supported.
function matches(el, selector) {
  return selector.split(',').map(part => part.trim()).some(part => {
    const m = /^([a-z0-9]+)?((?:\.[\w-]+)*)((?:\[[^\]]+\])*)$/.exec(part);
    if (!m) return false;
    if (m[1] && el.tagName !== m[1]) return false;
    for (const cls of (m[2] || '').split('.').filter(Boolean)) if (!el.classList.has(cls)) return false;
    for (const attr of (m[3] || '').match(/\[[^\]]+\]/g) || []) {
      const [, name, value] = /^\[([^=\]]+)(?:="([^"]*)")?\]$/.exec(attr);
      if (el.getAttribute(name) === null) return false;
      if (value !== undefined && el.getAttribute(name) !== value) return false;
    }
    return true;
  });
}
class El {
  constructor(doc, tagName = 'div') {
    Object.assign(this, { doc, tagName, attrs: {}, children: [], parent: null, listeners: {}, dataset: {}, hidden: false, disabled: false, inert: false, value: '', required: false, _text: '' });
    this.classList = { set: new Set(), add: (...c) => c.forEach(x => this.classList.set.add(x)), remove: (...c) => c.forEach(x => this.classList.set.delete(x)), has: c => this.classList.set.has(c), contains: c => this.classList.set.has(c) };
  }
  get className() { return [...this.classList.set].join(' '); }
  set className(v) { this.classList.set = new Set(v.split(/\s+/).filter(Boolean)); }
  get textContent() { return this.children.length ? this.children.map(c => c.textContent).join('') : this._text; }
  set textContent(v) { this.children = []; this._text = String(v); }
  get isConnected() { let n = this; while (n.parent) n = n.parent; return n === this.doc.body; }
  setAttribute(n, v) { this.attrs[n] = String(v); }
  getAttribute(n) { return n in this.attrs ? this.attrs[n] : null; }
  removeAttribute(n) { delete this.attrs[n]; }
  append(...nodes) { for (const n of nodes) { n.parent?.children.splice(n.parent.children.indexOf(n), 1); n.parent = this; this.children.push(n); } }
  replaceChildren(...nodes) { this.children.forEach(c => { c.parent = null; }); this.children = []; this._text = ''; this.append(...nodes); }
  remove() { this.parent?.children.splice(this.parent.children.indexOf(this), 1); this.parent = null; }
  addEventListener(n, f) { (this.listeners[n] ||= []).push(f); }
  removeEventListener(n, f) { this.listeners[n] = (this.listeners[n] || []).filter(x => x !== f); }
  dispatch(n, event = {}) {
    event.target ||= this; event.preventDefault ||= () => { event.defaultPrevented = true; };
    for (let node = this; node; node = node.parent) for (const f of node.listeners[n] || []) f(event);
    return event;
  }
  closest(selector) { for (let n = this; n; n = n.parent) if (matches(n, selector)) return n; return null; }
  querySelectorAll(selector) { const out = []; const walk = n => { for (const c of n.children) { if (matches(c, selector)) out.push(c); walk(c); } }; walk(this); return out; }
  querySelector(selector) { return this.querySelectorAll(selector)[0] ?? null; }
  contains(node) { for (let n = node; n; n = n.parent) if (n === this) return true; return false; }
  focus() { this.doc.activeElement = this; }
  reset() {}
  reportValidity() { return true; }
}

function build() {
  const doc = new EventTarget();
  doc.body = new El(doc, 'body');
  doc.activeElement = null;
  doc.createElement = tag => new El(doc, tag);
  const el = (tag, attrs = {}, parent) => { const e = new El(doc, tag); for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v); parent?.append(e); return e; };
  const header = el('header', {}, doc.body);
  const root = el('section', { 'data-child-manager': '' }, doc.body);
  Object.assign(root.dataset, { apiUrl: '/api/children', loginUrl: '/login', completeAvailable: 'true', sensitiveAllowed: 'true', archiveAvailable: 'true', requiredFields: '' });
  const list = el('ul', { 'data-child-list': '' }, root);
  const actions = el('div', {}, root);
  const fresh = el('button', { 'data-child-new': '' }, actions);
  const reload = el('button', { 'data-child-reload': '' }, actions);
  const feedback = el('p', { 'data-child-feedback': '' }, root);
  const modal = el('section', { 'data-child-modal': '', role: 'dialog', 'aria-modal': 'true' }, root);
  const dialogEl = el('div', { class: 'modal-dialog' }, modal);
  const title = el('h2', { 'data-child-form-title': '', tabindex: '-1' }, dialogEl);
  const form = el('form', { 'data-child-form': '' }, dialogEl);
  form.elements = { relation: new El(doc, 'input'), allergy: new El(doc, 'textarea') };
  const parts = {};
  for (const name of ['general', 'sensitive', 'sensitive-notice', 'policy-notice', 'modal-feedback']) parts[name] = el('div', { ['data-child-' + name]: '' }, dialogEl);
  const draft = el('button', { type: 'submit', 'data-child-draft': '' }, dialogEl); draft.value = 'DRAFT';
  const complete = el('button', { type: 'submit', 'data-child-complete': '' }, dialogEl); complete.value = 'COMPLETE';
  const archive = el('button', { 'data-child-archive': '' }, dialogEl);
  const modalReload = el('button', { 'data-child-modal-reload': '' }, dialogEl);
  const close = el('button', { 'data-child-close': '' }, dialogEl);
  return { doc, root, header, list, fresh, reload, feedback, modal, title, form, parts, draft, complete, archive, modalReload, close };
}

const childRecord = (id, relation) => ({ childId: id, relation, birthYearMonth: '2020-03', writeStatus: 'DRAFT', revision: 2, allergy: null });
function harness({ responses = {}, dialogResult = { isConfirmed: true } } = {}) {
  const f = build(); const calls = [], fired = [], gates = {};
  const state = { items: [childRecord('c1', '조카'), childRecord('c2', '첫째')] };
  const csrf = { content: 'token' };
  f.doc.querySelector = sel => sel.includes('csrf') ? csrf : sel === '[data-child-manager]' ? f.root : null;
  const view = new EventTarget(); view.location = { assign() {} }; view.crypto = globalThis.crypto;
  const json = (body, status = 200) => ({ ok: status < 400, status, json: async () => body });
  const fetcher = async (url, options = {}) => {
    const method = options.method || 'GET'; const key = method + ' ' + url; calls.push(key);
    if (gates[key]) await gates[key].promise;
    if (responses[key]) return responses[key]();
    if (url === '/api/children/form-policy') return json({ completeAvailable: true, sensitiveAllowed: true, archiveAvailable: true, requiredFields: [] });
    if (url === '/api/children') return json(state.items);
    const id = decodeURIComponent(url.split('/').pop());
    if (method === 'GET') return json({ ...state.items.find(x => x.childId === id), revision: 2 });
    if (method === 'PUT') return json({ childId: id, revision: 3 });
    if (method === 'DELETE') { state.items = state.items.filter(x => x.childId !== id); return { ok: true, status: 204 }; }
    throw new Error('unexpected ' + key);
  };
  const dialog = { fire: async opts => { fired.push(opts); return typeof dialogResult === 'function' ? dialogResult(opts) : dialogResult; } };
  const spec = { fields: ['relation', 'allergy'], sensitiveFields: ['allergy'], label: '아이정보', prefix: 'child', idKey: 'childId', messages: {},
    card: record => ({ title: record.relation || '아이', meta: record.birthYearMonth || '생년월 미입력' }), cardName: title => title + ' 아이정보 ' };
  const withApp = async work => {
    const old = [globalThis.window, globalThis.fetch]; globalThis.window = view; globalThis.fetch = fetcher;
    let release;
    try { release = registerRecordForm(f.doc, dialog, spec); await work(release); } finally { release?.(); [globalThis.window, globalThis.fetch] = old; }
  };
  return { f, calls, fired, gates, state, withApp };
}
const cardButton = (f, id) => f.list.querySelectorAll('[data-child-id]').find(b => b.getAttribute('data-child-id') === id);
const isOpen = f => f.modal.classList.has('shown') && f.modal.classList.has('in');
async function loadList(h) { h.f.reload.dispatch('click'); await ticks(); }
async function openEdit(h, id = 'c1') {
  await loadList(h);
  const button = cardButton(h.f, id); button.dispatch('click'); await ticks();
  return button;
}

test('edit shows the modal only after the detail loads, keeps other cards enabled and marks the loading card', async () => {
  const h = harness(); await h.withApp(async () => {
    await loadList(h);
    const gate = h.gates['GET /api/children/c1'] = deferred();
    cardButton(h.f, 'c1').dispatch('click'); await ticks();
    const loading = cardButton(h.f, 'c1');
    assert.equal(isOpen(h.f), false);
    assert.equal(loading.getAttribute('aria-busy'), 'true');
    assert.match(loading.textContent, /불러오는 중/);
    assert.equal(cardButton(h.f, 'c2').disabled, false);
    assert.equal(h.f.fresh.disabled, false);
    loading.dispatch('click'); await ticks();
    gate.resolve(); await ticks();
    assert.equal(isOpen(h.f), true);
    assert.equal(h.calls.filter(c => c === 'GET /api/children/c1').length, 1);
    assert.equal(h.f.doc.activeElement, h.f.title);
    assert.equal(h.f.root.inert, true);
    assert.equal(h.f.header.inert, true);
    assert.equal(h.f.modal.inert, false);
    assert.match(h.f.title.textContent, /아이정보 수정/);
    assert.equal(cardButton(h.f, 'c1').getAttribute('aria-busy'), null);
  });
});

test('card edit button accessible name includes the record', async () => {
  const h = harness(); await h.withApp(async () => {
    await loadList(h);
    const button = cardButton(h.f, 'c1');
    assert.equal(button.textContent, '조카 아이정보 수정');
    assert.equal(button.querySelectorAll('.sr-only').length, 1);
  });
});

test('new opens the modal empty immediately without a request and Escape closes it returning focus', async () => {
  const h = harness(); await h.withApp(async () => {
    h.f.fresh.dispatch('click'); await ticks();
    assert.equal(isOpen(h.f), true);
    assert.deepEqual(h.calls, []);
    assert.equal(h.f.title.textContent, '새 아이정보');
    h.f.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(isOpen(h.f), false);
    assert.equal(h.f.root.inert, false);
    assert.equal(h.f.doc.activeElement, h.f.fresh);
    assert.deepEqual(h.fired, []);
  });
});

test('Escape after edit returns focus to the same record card button', async () => {
  const h = harness(); await h.withApp(async () => {
    await openEdit(h);
    h.f.modal.dispatch('keydown', { key: 'Escape' }); await ticks();
    assert.equal(isOpen(h.f), false);
    assert.equal(h.f.doc.activeElement, cardButton(h.f, 'c1'));
    assert.equal(h.f.doc.activeElement.isConnected, true);
  });
});

test('Tab on the last control wraps to the first control of the modal', async () => {
  const h = harness(); await h.withApp(async () => {
    h.f.fresh.dispatch('click'); await ticks();
    h.f.close.focus();
    const event = h.f.modal.dispatch('keydown', { key: 'Tab', shiftKey: false });
    const buttons = h.f.modal.querySelectorAll('button').filter(b => !b.disabled && !b.hidden);
    assert.equal(event.defaultPrevented, true);
    assert.equal(h.f.doc.activeElement, buttons[0]);
  });
});

test('closing with unsaved input asks first and stays open when declined', async () => {
  let answer = false; const h = harness({ dialogResult: () => ({ isConfirmed: answer }) });
  await h.withApp(async () => {
    h.f.fresh.dispatch('click'); await ticks();
    h.f.form.dispatch('input'); h.f.close.dispatch('click'); await ticks();
    assert.equal(h.fired.length, 1);
    assert.equal(isOpen(h.f), true);
    answer = true; h.f.close.dispatch('click'); await ticks();
    assert.equal(h.fired.length, 2);
    assert.equal(isOpen(h.f), false);
  });
});

test('save success closes the modal, refreshes the list, highlights and focuses the saved card', async () => {
  const h = harness(); await h.withApp(async () => {
    await openEdit(h);
    h.f.form.dispatch('input');
    h.f.form.dispatch('submit', { submitter: h.f.complete }); await ticks(10);
    assert.ok(h.calls.includes('PUT /api/children/c1'));
    assert.equal(isOpen(h.f), false);
    assert.equal(h.f.root.inert, false);
    const saved = cardButton(h.f, 'c1');
    assert.equal(h.f.doc.activeElement, saved);
    assert.ok(saved.closest('li').classList.has('record-card-saved'));
    assert.equal(h.f.feedback.textContent, '아이정보를 작성완료했습니다.');
  });
});

test('save failure keeps the modal open with inline feedback and an error dialog', async () => {
  const h = harness({ responses: { 'PUT /api/children/c1': () => ({ ok: false, status: 400, json: async () => ({ code: 'X' }) }) } });
  await h.withApp(async () => {
    await openEdit(h);
    h.f.form.dispatch('submit', { submitter: h.f.draft }); await ticks(10);
    assert.equal(isOpen(h.f), true);
    assert.equal(h.f.parts['modal-feedback'].textContent, '입력값을 확인해 주세요.');
    assert.ok(h.fired.some(o => o.icon === 'error'));
  });
});

test('archive success closes the modal and refreshes the list', async () => {
  const h = harness(); await h.withApp(async () => {
    await openEdit(h);
    h.f.archive.dispatch('click'); await ticks(10);
    assert.equal(isOpen(h.f), false);
    assert.equal(cardButton(h.f, 'c1'), undefined);
    assert.equal(h.f.feedback.textContent, '아이정보를 현재 목록에서 삭제했습니다.');
  });
});

test('stale revision disables card actions until reload but keeps modal reload available', async () => {
  const h = harness({ responses: { 'PUT /api/children/c1': () => ({ ok: false, status: 412, json: async () => ({}) }) } });
  await h.withApp(async () => {
    await openEdit(h);
    h.f.form.dispatch('submit', { submitter: h.f.draft }); await ticks(10);
    assert.equal(isOpen(h.f), true);
    assert.equal(cardButton(h.f, 'c2').disabled, true);
    assert.equal(h.f.draft.disabled, true);
    assert.equal(h.f.modalReload.disabled, false);
    assert.equal(h.f.modalReload.hidden, false);
  });
});

test('cleanup removes the moved modal and restores background interaction', async () => {
  const h = harness(); await h.withApp(async release => {
    h.f.fresh.dispatch('click'); await ticks();
    release();
    assert.equal(h.f.root.inert, false);
    assert.equal(h.f.modal.isConnected, false);
  });
});

const page = name => readFileSync(new URL('../src/main/webapp/WEB-INF/templates/' + name, import.meta.url), 'utf8');
for (const [name, prefix] of [['children.html', 'child'], ['care-demands.html', 'demand']]) {
  test(name + ' renders a KRDS modal dialog and record cards', () => {
    const html = page(name);
    assert.match(html, new RegExp('<section[^>]*data-' + prefix + '-modal[^>]*role="dialog"[^>]*aria-modal="true"[^>]*aria-labelledby="' + prefix + '-modal-title"'));
    assert.match(html, new RegExp('<section[^>]*class="krds-modal'));
    assert.match(html, new RegExp('<h2[^>]*id="' + prefix + '-modal-title"[^>]*class="modal-title"|<h2[^>]*class="modal-title"[^>]*id="' + prefix + '-modal-title"'));
    for (const cls of ['modal-dialog', 'modal-content', 'modal-header', 'modal-conts', 'conts-area', 'modal-btn', 'modal-back', 'btn-close']) assert.match(html, new RegExp('class="[^"]*' + cls));
    assert.match(html, /class="record-card"/);
    assert.match(html, /class="sr-only"/);
    assert.doesNotMatch(html, /style=/);
  });
}

test('modal forms use KRDS medium controls and a two-column grid scoped to the modal on wide screens', () => {
  for (const name of ['children.html', 'care-demands.html']) {
    const html = page(name);
    const fields = html.slice(html.indexOf('<form'));
    assert.doesNotMatch(fields, /<(?:input|select)(?![^>]*type="hidden")(?![^>]*data-birth)[^>]*class="krds-(?:input|form-select)"/);
    assert.match(fields, /class="krds-form-select medium"/);
    assert.match(fields, /<textarea[^>]*rows="3"/);
  }
  const css = readFileSync(new URL('../src/main/resources/static/assets/site.css', import.meta.url), 'utf8');
  assert.match(css, /@media \(min-width: 768px\) \{ \.record-modal \.child-fields \{ grid-template-columns: repeat\(2, minmax\(0, 1fr\)\); \} \}/);
  assert.match(css, /\.record-modal \.child-fields \{[^}]*grid-template-columns: minmax\(0, 1fr\);[^}]*gap: var\(--krds-gap-4\)/);
  assert.match(css, /\.record-modal \.record-field-wide[^{]*\{ grid-column: 1 \/ -1; \}/);
  assert.match(css, /max-width: 767px\) \{[^]*size-height-6/);
});

test('record pages offer one reload control and the birth year and month sit side by side in the modal',()=>{
  const read=name=>readFileSync(new URL('../src/main/webapp/WEB-INF/templates/'+name,import.meta.url),'utf8');
  for(const page of ['children.html','care-demands.html'])assert.doesNotMatch(read(page),/화면 다시 불러오기/,page);
  const css=readFileSync(new URL('../src/main/resources/static/assets/site.css',import.meta.url),'utf8');
  assert.match(css,/\.record-modal \.profile-group \{[^}]*grid-column: 1 \/ -1/);
});

test('care time inputs span the modal width so the full date and time stay visible',()=>{
  const html=readFileSync(new URL('../src/main/webapp/WEB-INF/templates/care-demands.html',import.meta.url),'utf8');
  for(const name of ['careStartAt','careEndAt'])assert.match(html,new RegExp('<div class="table-filter record-field-wide"><label for="demand-'+name+'"'),name);
});
