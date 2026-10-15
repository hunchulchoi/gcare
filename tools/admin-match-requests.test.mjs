import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const template = readFileSync(new URL('../src/main/webapp/WEB-INF/templates/admin-match-requests.html', import.meta.url), 'utf8');
const source = readFileSync(new URL('../src/main/frontend/admin-match-requests.js', import.meta.url), 'utf8');
const load = () => import('../src/main/frontend/admin-match-requests.js');

test('page has a detail panel with timeline and audit tables and no inline script or blocking dialog', () => {
  assert.doesNotMatch(template, /<script(?![^>]*\bsrc=)[^>]*>/);
  assert.doesNotMatch(template, /\balert\(|\bconfirm\(|hx-confirm|x-data|@click/);
  for (const hook of ['data-match-detail', 'data-detail-events', 'data-detail-audits', 'data-match-cancel', 'data-detail-close']) assert.match(template, new RegExp(hook), hook);
  assert.match(template, /integrity="sha384-[^"]+" crossorigin="anonymous"/);
});

test('cancellation waits for a SweetAlert2 reason, sends the CSRF header and the expected status, and re-fetches', () => {
  assert.match(source, /swal\.fire/);
  assert.match(source, /input:'textarea'/);
  assert.match(source, /csrf-token/);
  assert.match(source, /expectedStatus/);
  assert.match(source, /\/cancel/);
  assert.match(source, /showDemoNotification/);
  assert.match(source, /await load\(\)/);
  assert.match(source, /AbortController/);
  assert.doesNotMatch(source, /innerHTML|\balert\(|\bconfirm\(|hx-confirm/);
});

test('requested, approved and confirmed requests offer the administrator cancellation', async () => {
  const { adminCancellable } = await load();
  assert.equal(adminCancellable('REQUESTED'), true);
  assert.equal(adminCancellable('APPROVED'), true);
  assert.equal(adminCancellable('CONFIRMED'), true);
  assert.equal(adminCancellable('CANCELLED'), false);
});

test('messages and evidence labels are fixed text', async () => {
  const { cancelMessage, evidenceLabel } = await load();
  assert.match(cancelMessage(409, 'MATCH_STATE_CONFLICT'), /이미 바뀌어/);
  assert.match(cancelMessage(409, 'MATCH_NOT_ADMIN_CANCELLABLE'), /이미 취소되었거나/);
  assert.match(cancelMessage(403, undefined), /관리자 권한/);
  assert.match(cancelMessage(500, '<b>'), /확인하지 못했습니다/);
  assert.equal(evidenceLabel(null), '—');
  assert.equal(evidenceLabel('CONFIRMATION_EVIDENCE'), '양측 확정 증거');
  assert.equal(evidenceLabel('<b>x</b>'), '<b>x</b>');
});

test('registration ignores unrelated pages', async () => {
  const { registerAdminMatchRequests } = await load();
  assert.equal(typeof registerAdminMatchRequests({ querySelector: () => null }, {}), 'function');
});

test('row validation uses the shared match status catalog, not a removed local map', async () => {
  const { readFileSync } = await import('node:fs');
  const code = readFileSync(new URL('../src/main/frontend/admin-match-requests.js', import.meta.url), 'utf8');
  assert.doesNotMatch(code, /\bstates\b/);
});
