import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

// Request/dialog contracts that used to be asserted on rendered inline scripts in the MockMvc page tests.
const names = ['activity-reports', 'admin-member-directory', 'admin-match-requests', 'admin-voucher-eligible-users', 'admin-review-expiries', 'voucher-amount-rules', 'satisfaction-reviews', 'voucher-claims'];
const source = name => readFileSync(new URL(`../src/main/frontend/${name}.js`, import.meta.url), 'utf8');

test('modules never use blocking browser dialogs', () => {
  for (const name of names) assert.doesNotMatch(source(name), /\balert\(|\bconfirm\(|hx-confirm/, name);
});

test('read-only pages keep their modules free of mutating requests', () => {
  for (const name of ['admin-member-directory', 'admin-match-requests', 'admin-review-expiries'])
    assert.doesNotMatch(source(name), /method\s*:\s*['"](POST|PUT|PATCH|DELETE)['"]/, name);
});

test('writing modules keep their request and confirmation contract', () => {
  const eligible = source('admin-voucher-eligible-users');
  assert.match(eligible, /method:'PUT'/);
  assert.match(eligible, /method:'DELETE'/);
  assert.match(eligible, /If-Match/);
  assert.match(eligible, /data-eligible-action/);
  for (const name of ['activity-reports', 'satisfaction-reviews', 'voucher-claims']) {
    assert.match(source(name), /csrf-token/, name);
    assert.match(source(name), /swal\.mixin/, `${name} confirms through SweetAlert2`);
  }
  assert.match(source('activity-reports'), /csrfHeaders\(\)/);
  assert.match(source('activity-reports'), /reasonCodesFinal/);
  for (const name of ['admin-member-directory', 'admin-match-requests']) assert.match(source(name), /nameSearchAvailable/, name);
});
