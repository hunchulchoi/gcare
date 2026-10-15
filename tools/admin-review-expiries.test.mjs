import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createDebounce, dayLabel, noticeLabels, noticeTargets, noticeSummary } from '../src/main/frontend/admin-review-expiries.js';

const source = readFileSync(new URL('../src/main/frontend/admin-review-expiries.js', import.meta.url), 'utf8');

test('D-day label counts down to the expiry and up after it', () => {
  assert.equal(dayLabel(10), 'D-10');
  assert.equal(dayLabel(0), 'D-day');
  assert.equal(dayLabel(-3), 'D+3');
});

test('notice labels cover every server status', () => {
  assert.deepEqual(Object.keys(noticeLabels).sort(), ['FAILED', 'NONE', 'NOTIFIED', 'PENDING']);
});

test('notice targets are unique caregiver and expiry pairs', () => {
  const rows = [{ memberId: 'a', validTo: '2030-01-01' }, { memberId: 'a', validTo: '2030-01-01' }, { memberId: 'a', validTo: '2030-02-01' }, { memberId: 'b', validTo: '2030-01-01' }];
  assert.deepEqual(noticeTargets(rows), [{ memberId: 'a', validTo: '2030-01-01' }, { memberId: 'a', validTo: '2030-02-01' }, { memberId: 'b', validTo: '2030-01-01' }]);
});

test('notice summary counts created and skipped targets', () => {
  assert.match(noticeSummary({ created: 2, skipped: 1 }), /2건/);
  assert.match(noticeSummary({ created: 2, skipped: 1 }), /1건/);
});

test('debounce waits 300ms, restarts on every call and can be cancelled', () => {
  const timers = [];
  let now = 0;
  let runs = 0;
  const fake = { setTimeout: (fn, ms) => { const t = { fn, at: now + ms, live: true }; timers.push(t); return t; }, clearTimeout: t => { t.live = false; } };
  const advance = ms => { now += ms; for (const t of timers) if (t.live && t.at <= now) { t.live = false; t.fn(); } };
  const debounce = createDebounce(() => { runs++; }, undefined, fake);
  debounce.call(); advance(299); assert.equal(runs, 0);
  debounce.call(); advance(299); assert.equal(runs, 0);
  advance(1); assert.equal(runs, 1);
  debounce.call(); debounce.cancel(); advance(1000); assert.equal(runs, 1);
});

test('module sends notices with CSRF through a SweetAlert2 confirmation and shows the demo preview', () => {
  assert.match(source, /method:\s*'POST'/);
  assert.match(source, /csrf-token/);
  assert.match(source, /swal\.fire/);
  assert.match(source, /showDemoNotification/);
  assert.doesNotMatch(source, /\balert\(|\bconfirm\(|hx-confirm/);
});
