import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync } from 'node:fs';
import { krdsCheck } from '../src/main/frontend/krds-check.js';

const dir = new URL('../src/main/frontend/', import.meta.url);
const modules = readdirSync(dir).filter(f => f.endsWith('.js') && f !== 'krds-check.js').map(f => [f, readFileSync(new URL(f, dir), 'utf8')]);

test('JS-built checkboxes and radios are wrapped in the KRDS form-check structure', () => {
  for (const [name, source] of modules) {
    const created = (source.match(/\.type\s*=\s*['"](?:checkbox|radio)['"]/g) || []).length;
    if (!created) continue;
    const wrapped = (source.match(/krdsCheck\(/g) || []).length + (source.match(/krds-form-check/g) || []).length;
    assert.ok(wrapped >= created, `${name}: ${created} checkbox/radio created but only ${wrapped} wrapped in krds-form-check`);
  }
});

test('krdsCheck builds div.krds-form-check > input + label with a name containing the visible text', () => {
  const make = () => ({ children: [], attrs: {}, append(...items) { this.children.push(...items); }, setAttribute(k, v) { this.attrs[k] = v; } });
  const doc = { createElement: () => make() };
  const input = make();
  const wrap = krdsCheck(doc, input, '선택', '청구 7 선택');
  assert.equal(wrap.className, 'krds-form-check');
  assert.equal(wrap.children[0], input);
  assert.equal(wrap.children[1].htmlFor, input.id);
  assert.equal(wrap.children[1].textContent, '선택');
  assert.ok(input.attrs['aria-label'].includes(wrap.children[1].textContent));
  assert.notEqual(krdsCheck(doc, make(), 'a').children[0].id, input.id);
});
