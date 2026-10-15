import test from 'node:test';
import assert from 'node:assert/strict';
import { canonicalCode, fillSelect, renderCheckGroup, readCheckGroup } from '../src/main/frontend/code-controls.js';

function element(tag) {
  return {
    tag, children: [], attrs: {}, value: '', checked: false,
    append(...items) { this.children.push(...items); },
    replaceChildren(...items) { this.children = [...items]; },
    setAttribute(key, value) { this.attrs[key] = value; },
    get options() { return this.children; },
    querySelectorAll(selector) {
      const found = [];
      const walk = node => { for (const child of node.children || []) { if (child.type === 'checkbox') found.push(child); walk(child); } };
      assert.equal(selector, 'input[type="checkbox"]');
      walk(this);
      return found;
    },
  };
}
const doc = { createElement: element };

test('aliases resolve to the catalog value and unknown codes stay as stored', () => {
  assert.equal(canonicalCode('gender', 'F'), 'FEMALE');
  assert.equal(canonicalCode('gender', '남'), 'MALE');
  assert.equal(canonicalCode('gender', 'MALE'), 'MALE');
  assert.equal(canonicalCode('gender', 'X'), 'X');
  assert.equal(canonicalCode('gender', null), '');
});

test('select has an empty choice, Korean option labels and keeps an unknown stored code', () => {
  const select = element('select');
  fillSelect(doc, select, 'gender', '선택해 주세요', 'F');
  assert.deepEqual(select.options.map(option => [option.value, option.textContent]), [['', '선택해 주세요'], ['FEMALE', '여성'], ['MALE', '남성']]);
  assert.equal(select.value, 'FEMALE');
  fillSelect(doc, select, 'gender', '선택해 주세요', 'OTHER');
  assert.equal(select.options.at(-1).value, 'OTHER');
  assert.equal(select.value, 'OTHER');
  fillSelect(doc, select, 'gender', '선택해 주세요');
  assert.equal(select.options.length, 3);
  assert.equal(select.value, '');
});

test('checkbox group shows Korean labels, checks stored codes and never drops an unknown code', () => {
  const box = element('div');
  renderCheckGroup(doc, box, 'careType', ['AFTER_SCHOOL', 'LEGACY_CODE']);
  const wraps = box.children;
  assert.ok(wraps.every(wrap => wrap.className === 'krds-form-check'));
  const labels = wraps.map(wrap => wrap.children[1].textContent);
  assert.ok(labels.includes('방과후 돌봄'));
  assert.equal(labels.at(-1), 'LEGACY_CODE');
  assert.deepEqual(readCheckGroup(box), ['AFTER_SCHOOL', 'LEGACY_CODE']);
  renderCheckGroup(doc, box, 'careType', []);
  assert.deepEqual(readCheckGroup(box), []);
});

import { readFileSync } from 'node:fs';
const page = name => readFileSync(new URL('../src/main/webapp/WEB-INF/templates/' + name, import.meta.url), 'utf8');

test('care demand and child forms use selects for coded fields', () => {
  const demands = page('care-demands.html'), children = page('children.html');
  for (const name of ['regionCode', 'careType']) {
    assert.match(demands, new RegExp('<select[^>]*name="' + name + '"'));
    assert.doesNotMatch(demands, new RegExp('<input[^>]*name="' + name + '"'));
  }
  assert.match(children, /<select[^>]*name="gender"/);
  assert.doesNotMatch(demands, /demand\.careType|demand\.regionCode/, 'server-rendered list must not print raw codes');
});
