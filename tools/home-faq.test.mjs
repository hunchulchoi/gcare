import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const home = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/home.html', import.meta.url), 'utf8');
const section = home.match(/<section[^>]*aria-labelledby="home-faq-title"[\s\S]*?<\/section>/)?.[0] ?? '';

test('home has a 자주 묻는 질문 section built from KRDS accordion markup', () => {
  assert.match(section, /<h2 id="home-faq-title"[^>]*>자주 묻는 질문<\/h2>/);
  assert.match(section, /class="krds-accordion"[^>]*data-accordion/);
  const items = section.match(/<div class="accordion-item">/g) ?? [];
  assert.equal(items.length, 5);
  assert.equal((section.match(/<button type="button" class="btn-accordion"[^>]*aria-expanded="false"[^>]*aria-controls="faq-answer-\d"/g) ?? []).length, 5);
  assert.equal((section.match(/<div class="accordion-collapse" id="faq-answer-\d" role="region" aria-labelledby="faq-question-\d"/g) ?? []).length, 5);
  assert.equal((section.match(/class="accordion-body"/g) ?? []).length, 5);
  assert.doesNotMatch(section, /style="/);
});

test('the five questions are answered from facts already on the page and mark undecided policy', () => {
  for (const question of ['누가 돌보미가 되나요', '요청은 몇 명까지', '정보는 누구에게 공개', '동의를 확인하거나 철회', '바우처는 어떤 경우에 청구'])
    assert.ok(section.includes(question), question);
  assert.match(section, /최대 3명/);
  assert.match(section, /최종 확정된 돌보미에게만/);
  assert.match(section, /만족도·후기 작성/);
  assert.ok((section.match(/운영 정책 확정 후 안내/g) ?? []).length >= 3);
});

test('the FAQ makes no statistics or testimonial claims', () => {
  const text = section.replace(/<[^>]+>/g, ' ');
  assert.doesNotMatch(text, /\d+\s*(%|퍼센트|만\s*명|천\s*명|만\s*건)/);
  assert.doesNotMatch(text, /후기\s*:|“|”|만족도\s*\d/);
  assert.doesNotMatch(text, /공식|정부24|보건복지부/);
});

test('registerAccordion toggles one item at a time and keeps aria-expanded in sync', async () => {
  const { registerAccordion } = await import('../src/main/frontend/accordion.js');
  const node = () => {
    const set = new Set(); const attrs = {};
    return { classList: { add: c => set.add(c), remove: c => set.delete(c), toggle: (c, on) => (on ? set.add(c) : set.delete(c)), contains: c => set.has(c) },
      setAttribute: (k, v) => { attrs[k] = String(v); }, getAttribute: k => attrs[k] ?? null };
  };
  const items = [node(), node()]; const buttons = [node(), node()];
  buttons.forEach(button => button.setAttribute('aria-expanded', 'false'));
  const itemOf = new Map(buttons.map((button, i) => [button, items[i]]));
  const listeners = new Map();
  const root = { addEventListener: (type, fn) => listeners.set(type, fn), removeEventListener: type => listeners.delete(type),
    querySelectorAll: selector => (selector === '.accordion-item' ? items : buttons),
    dataset: {} };
  const doc = { querySelector: selector => (selector === '[data-accordion]' ? root : null) };
  const click = button => listeners.get('click')({ target: { closest: selector => (selector === '.btn-accordion' ? button : selector === '.accordion-item' ? itemOf.get(button) : null) } });
  const release = registerAccordion(doc);
  click(buttons[0]);
  assert.equal(buttons[0].getAttribute('aria-expanded'), 'true'); assert.ok(items[0].classList.contains('active')); assert.ok(buttons[0].classList.contains('active'));
  click(buttons[1]);
  assert.equal(buttons[0].getAttribute('aria-expanded'), 'false'); assert.ok(!items[0].classList.contains('active'));
  assert.equal(buttons[1].getAttribute('aria-expanded'), 'true');
  click(buttons[1]);
  assert.equal(buttons[1].getAttribute('aria-expanded'), 'false');
  release(); assert.equal(listeners.size, 0);
});
