import test from 'node:test';
import assert from 'node:assert/strict';
import { statusLabel, statusOptions, businessKeyText } from '../src/main/frontend/status-labels.js';

test('match status, cancel cause and actor role read as Korean', () => {
  assert.equal(statusLabel('matchStatus', 'CANCELLED'), '취소');
  assert.equal(statusLabel('cancelCause', 'AUTO_CANCEL'), '확정 기한 경과 자동 취소');
  assert.equal(statusLabel('cancelCause', 'CAREGIVER_DECLINED'), '돌보미 거절');
  assert.equal(statusLabel('cancelCause', 'ADMIN_CORRECTION'), '관리자 정정');
  assert.equal(statusLabel('actorRole', 'SYSTEM'), '시스템');
  assert.equal(statusLabel('resultCode', 'DEMO'), '데모(미발송)');
  assert.equal(statusLabel('cancelCause', null), '—');
});

test('a business send key reads as event, audience and reference', () => {
  const uuid = '86f24e04-57b8-4410-aa0c-f439217672ba';
  assert.equal(businessKeyText(`MATCH_AUTO_CANCELLED:${uuid}:CAREGIVER`), '매칭 자동 취소 · 돌보미 · 참조 86f24e04');
  assert.equal(businessKeyText(`SATISFACTION_REVIEW_REMINDER:${uuid}:NEXT_DAY`), '만족도·후기 작성 안내 · 익일 안내 · 참조 86f24e04');
  assert.equal(businessKeyText(`ACTIVITY_REPORT_REMINDER:${uuid}:MANUAL:20261015`), '활동 실적 등록 안내 · 수동 발송 · 2026-10-15 · 참조 86f24e04');
  assert.equal(businessKeyText(`VOUCHER_CLAIM_REJECTED:${uuid}`), '바우처 청구 반려 · 참조 86f24e04');
  assert.equal(businessKeyText('mystery-key'), 'mystery-key');
  assert.equal(businessKeyText(null), '-');
});

test('unknown codes stay visible and options list a group', () => {
  assert.equal(statusLabel('cancelCause', 'NEW_ONE'), 'NEW_ONE');
  assert.deepEqual(statusOptions('matchStatus')[0], { value: 'REQUESTED', label: '요청 중' });
});

test('screens do not carry raw codes or technical hints in their copy', async () => {
  const { readFileSync } = await import('node:fs');
  const read = path => readFileSync(new URL(`../${path}`, import.meta.url), 'utf8');
  const templates = 'src/main/webapp/WEB-INF/templates/';
  assert.doesNotMatch(read(`${templates}admin-review-expiries.html`), /YYYY-MM-DD/);
  assert.doesNotMatch(read(`${templates}admin-voucher-eligible-users.html`), /UTF-8\(선택 BOM\)|262144 bytes/);
  assert.match(read(`${templates}admin-notification-dispatches.html`), /<select id="nd-kind"[^>]*>.*매칭 자동 취소/);
  assert.match(read(`${templates}admin-statistics.html`), /<select id="statistics-region"/);
  assert.match(read('src/main/frontend/admin-statistics.js'), /codeLabel\('region'|KEY_GROUP/);
});
