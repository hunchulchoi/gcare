import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const frontend = name => readFileSync(new URL('../src/main/frontend/' + name, import.meta.url), 'utf8');
const template = name => readFileSync(new URL('../src/main/webapp/WEB-INF/templates/' + name, import.meta.url), 'utf8').replace(/<!--[\s\S]*?-->/g, '');

for (const page of ['favorite-caregivers', 'voucher-claims']) {
  test(`${page} user screen shows no identifier wording or raw caregiver ids`, () => {
    const html = template(page + '.html'), js = frontend(page + '.js');
    assert.ok(!html.includes('식별자'));
    assert.ok(!js.includes('식별자'));
    assert.ok(js.includes('displayLabel'));
    assert.doesNotMatch(js, /setCell\([^)]*'id'/);
    assert.doesNotMatch(js, /\$\{(row\.original|value|item)\.caregiverId\}/);
    assert.doesNotMatch(js, /\$\{id\}/);
  });
}

test('voucher claim screens show the category name instead of the code', () => {
  const js = frontend('voucher-claims.js');
  assert.ok(js.includes('categoryName'));
  assert.doesNotMatch(js, /cell\(tr, value\.categoryCode\)/);
  assert.doesNotMatch(js, /지원 분류 \$\{claim\.categoryCode\}/);
  assert.doesNotMatch(template('voucher-claims.html'), /name="q"/);
  const admin = frontend('admin-voucher-claims.js');
  assert.match(admin, /\['지원 분류', [^\]]*categoryName/);
});
