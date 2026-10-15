import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../src/main/frontend/admin-member-directory.js', import.meta.url), 'utf8');
const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-member-directory.html', import.meta.url), 'utf8');

test('list rows show name and account state and tolerate members without a profile or demand', () => {
  assert.match(source, /displayName/);
  assert.match(source, /row\.updatedAt!==null/);
  assert.match(source, /row\.profileId===null/);
  assert.match(template, />이름</);
  assert.match(template, />계정 상태</);
});

test('detail is a read-only GET with an encoded member id, abortable, rendered as text and restores focus', () => {
  assert.match(source, /encodeURIComponent\(memberId\)/);
  assert.match(source, /detailRequest\?\.abort\(\)/);
  assert.match(source, /opener\.focus\(\)/);
  assert.doesNotMatch(source, /innerHTML|method:\s*'(POST|PUT|PATCH|DELETE)'|\balert\(|\bconfirm\(|hx-confirm/);
  assert.match(template, /data-directory-detail /);
});

test('detail links stay inside the admin area', () => {
  assert.match(source, /link\.path\.startsWith\('\/admin\/'\)/);
});
