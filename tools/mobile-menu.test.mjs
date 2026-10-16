import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

// Mobile menu: a header button opens a full-height panel. The panel traps focus, makes the rest of the page inert,
// locks body scroll, and Escape or the close button returns focus to the opener.
const fixture = () => {
  const doc = new EventTarget(); doc.activeElement = null;
  const make = (extra = {}) => {
    const el = new EventTarget(); const set = new Set(); const attrs = {};
    Object.assign(el, {
      inert: false, parentElement: null, children: [],
      classList: { add: (...c) => c.forEach(x => set.add(x)), remove: (...c) => c.forEach(x => set.delete(x)),
        toggle: (c, on) => (on ? set.add(c) : set.delete(c)), contains: c => set.has(c) },
      setAttribute: (k, v) => { attrs[k] = String(v); }, getAttribute: k => attrs[k] ?? null, removeAttribute: k => { delete attrs[k]; },
      focus() { doc.activeElement = el; },
      contains(other) { return other === el || el.children.some(child => child.contains(other)); },
    }, extra);
    return el;
  };
  const link = make(), secondLink = make(), closeButton = make(), opener = make();
  const panel = make({ querySelectorAll: selector => (selector === '[data-mobile-menu-close]' ? [closeButton] : [closeButton, link, secondLink]) });
  panel.children = [closeButton, link, secondLink];
  const main = make(), footer = make(), headerTop = make();
  const header = make({ children: [headerTop, opener, panel] });
  const body = make({ children: [header, main, footer] });
  for (const child of header.children) child.parentElement = header;
  for (const child of body.children) child.parentElement = body;
  doc.body = body;
  const root = make({ querySelectorAll: () => [] });
  doc.querySelector = selector => ({ '[data-main-menu]': root, '[data-mobile-menu]': panel, '[data-mobile-menu-open]': opener }[selector] ?? null);
  const click = target => { const event = new Event('click'); Object.defineProperty(event, 'target', { value: target }); target.dispatchEvent(event); doc.dispatchEvent(event); };
  const key = (name, shiftKey = false) => { const event = new Event('keydown', { cancelable: true }); event.key = name; event.shiftKey = shiftKey; doc.dispatchEvent(event); return event; };
  return { doc, panel, opener, closeButton, link, secondLink, main, footer, headerTop, header, body, click, key };
};

test('the mobile menu button opens the panel, locks scroll, inerts the page and focuses the close button', async () => {
  const { registerMainMenu } = await import('../src/main/frontend/main-menu.js');
  const f = fixture(); const release = registerMainMenu(f.doc);
  f.click(f.opener);
  assert.ok(f.panel.classList.contains('is-open'));
  assert.equal(f.opener.getAttribute('aria-expanded'), 'true');
  assert.ok(f.body.classList.contains('is-gnb-mobile'));
  for (const part of [f.main, f.footer, f.headerTop, f.opener]) assert.equal(part.inert, true);
  assert.equal(f.panel.inert, false); assert.equal(f.header.inert, false);
  assert.equal(f.doc.activeElement, f.closeButton);
  release();
});

test('Escape, the close button and the backdrop close the mobile menu and return focus to the opener', async () => {
  const { registerMainMenu } = await import('../src/main/frontend/main-menu.js');
  const f = fixture(); const release = registerMainMenu(f.doc);
  f.click(f.opener); f.key('Escape');
  assert.ok(!f.panel.classList.contains('is-open'));
  assert.equal(f.opener.getAttribute('aria-expanded'), 'false');
  assert.ok(!f.body.classList.contains('is-gnb-mobile'));
  assert.equal(f.main.inert, false); assert.equal(f.opener.inert, false);
  assert.equal(f.doc.activeElement, f.opener);
  f.click(f.opener); f.click(f.closeButton);
  assert.ok(!f.panel.classList.contains('is-open')); assert.equal(f.doc.activeElement, f.opener);
  f.click(f.opener); f.click(f.panel);
  assert.ok(!f.panel.classList.contains('is-open'), 'a click on the backdrop (the panel itself) closes it');
  release();
});

test('a link inside the mobile menu closes it so same-page anchors do not leave the page locked', async () => {
  const { registerMainMenu } = await import('../src/main/frontend/main-menu.js');
  const f = fixture(); const release = registerMainMenu(f.doc);
  f.click(f.opener); f.click(f.link);
  assert.ok(!f.panel.classList.contains('is-open')); assert.equal(f.main.inert, false);
  release();
});

test('Tab wraps inside the open mobile menu in both directions', async () => {
  const { registerMainMenu } = await import('../src/main/frontend/main-menu.js');
  const f = fixture(); const release = registerMainMenu(f.doc);
  f.click(f.opener); f.secondLink.focus();
  const forward = f.key('Tab'); assert.equal(f.doc.activeElement, f.closeButton); assert.ok(forward.defaultPrevented);
  const backward = f.key('Tab', true); assert.equal(f.doc.activeElement, f.secondLink); assert.ok(backward.defaultPrevented);
  f.link.focus(); const middle = f.key('Tab'); assert.ok(!middle.defaultPrevented, 'inside the panel the browser moves focus');
  release();
});

test('releasing the menu restores an open page and removes listeners', async () => {
  const { registerMainMenu } = await import('../src/main/frontend/main-menu.js');
  const f = fixture(); const release = registerMainMenu(f.doc);
  f.click(f.opener); release();
  assert.ok(!f.panel.classList.contains('is-open')); assert.equal(f.main.inert, false); assert.ok(!f.body.classList.contains('is-gnb-mobile'));
  f.click(f.opener); assert.ok(!f.panel.classList.contains('is-open'));
});

const fragments = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/fragments.html', import.meta.url), 'utf8');

test('the header has a 전체 메뉴 button wired to a KRDS mobile menu panel listing the same groups', () => {
  const opener = fragments.match(/<button[^>]*data-mobile-menu-open[^>]*>[\s\S]*?<\/button>/)?.[0] ?? '';
  assert.match(opener, /aria-controls="mobile-nav"/); assert.match(opener, /aria-expanded="false"/);
  assert.match(opener, /ico-all/); assert.match(opener, /전체 메뉴/);
  const panel = fragments.match(/<div[^>]*data-mobile-menu>[\s\S]*?<\/header>/)?.[0] ?? '';
  assert.match(panel, /id="mobile-nav"/); assert.match(panel, /class="krds-main-menu-mobile/);
  assert.match(panel, /role="dialog"/); assert.match(panel, /aria-modal="true"/);
  assert.match(panel, /<button[^>]*data-mobile-menu-close[\s\S]*?전체 메뉴 닫기/);
  assert.match(panel, /class="gnb-sub-list"[^>]*th:each="group : \$\{headerMenus\}"/);
  assert.match(panel, /th:each="item : \$\{group\.items\}"/);
  for (const label of ['서비스 소개', '이용 안내', '로그인']) assert.ok(fragments.split(label).length >= 3, `${label} appears in both the desktop and the mobile menu`);
  assert.doesNotMatch(fragments, /style="/);
});
