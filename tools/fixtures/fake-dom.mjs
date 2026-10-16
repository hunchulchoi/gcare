// Minimal DOM stub shared by the modal tests: supports tag, .class and [attr] / [attr="value"] selectors only.
export const tick = () => new Promise(resolve => setImmediate(resolve));
export const ticks = async (count = 8) => { for (let i = 0; i < count; i++) await tick(); };
export const deferred = () => { let resolve; const promise = new Promise(done => { resolve = done; }); return { promise, resolve }; };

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

export class El {
  constructor(doc, tagName = 'div') {
    Object.assign(this, { doc, tagName, attrs: {}, children: [], parent: null, listeners: {}, hidden: false, disabled: false, inert: false, value: '', required: false, type: '', _text: '' });
    // dataset writes mirror to data-* attributes like a real element so attribute selectors match.
    this.dataset = new Proxy({}, { set: (target, key, value) => { target[key] = String(value); this.attrs['data-' + String(key).replace(/[A-Z]/g, c => '-' + c.toLowerCase())] = String(value); return true; } });
    this.classList = { set: new Set(), add: (...c) => c.forEach(x => this.classList.set.add(x)), remove: (...c) => c.forEach(x => this.classList.set.delete(x)), has: c => this.classList.set.has(c), contains: c => this.classList.set.has(c), toggle: (c, on) => (on ?? !this.classList.set.has(c)) ? this.classList.set.add(c) : this.classList.set.delete(c) };
  }
  get className() { return [...this.classList.set].join(' '); }
  set className(v) { this.classList.set = new Set(v.split(/\s+/).filter(Boolean)); }
  get textContent() { return this.children.length ? this.children.map(c => c.textContent).join('') : this._text; }
  set textContent(v) { this.children.forEach(c => { c.parent = null; }); this.children = []; this._text = String(v); }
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
    for (let node = this; node; node = node.parent) for (const f of [...(node.listeners[n] || [])]) f(event);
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

export function fakeDocument() {
  const doc = new EventTarget();
  doc.body = new El(doc, 'body');
  doc.activeElement = null;
  doc.createElement = tag => new El(doc, tag);
  doc.el = (tag, attrs = {}, parent) => { const e = new El(doc, tag); for (const [k, v] of Object.entries(attrs)) e.setAttribute(k, v); parent?.append(e); return e; };
  return doc;
}
