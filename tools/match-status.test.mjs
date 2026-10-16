import test from 'node:test';
import assert from 'node:assert/strict';
import { matchBadge, matchSteps, fillStatusCell } from '../src/main/frontend/match-status.js';

test('each status code maps to a Korean label and a KRDS badge tone', () => {
  assert.deepEqual(matchBadge({ status: 'REQUESTED' }), { label: '요청 중', tone: 'bg-light-information' });
  assert.deepEqual(matchBadge({ status: 'APPROVED' }), { label: '승인', tone: 'bg-light-warning' });
  assert.deepEqual(matchBadge({ status: 'CONFIRMED' }), { label: '확정', tone: 'bg-light-success' });
  assert.deepEqual(matchBadge({ status: 'CANCELLED', cancelCause: null }), { label: '취소', tone: 'bg-light-gray' });
  assert.deepEqual(matchBadge({ status: 'CANCELLED', cancelCause: 'CAREGIVER_DECLINED' }), { label: '거절', tone: 'bg-light-danger' });
  assert.deepEqual(matchBadge({ status: 'CANCELLED', cancelCause: 'AUTO_CANCEL' }), { label: '자동취소', tone: 'bg-light-gray' });
  assert.equal(matchBadge({ status: 'CANCELLED', cancelCause: 'ADMIN_CORRECTION' }).label, '취소');
});

test('the three-step progress marks the current step and shows cancelled requests as ended', () => {
  const states = row => matchSteps(row).map(step => `${step.label}:${step.state}`);
  assert.deepEqual(states({ status: 'REQUESTED' }), ['요청:current', '승인:upcoming', '확정:upcoming']);
  assert.deepEqual(states({ status: 'APPROVED' }), ['요청:done', '승인:current', '확정:upcoming']);
  assert.deepEqual(states({ status: 'CONFIRMED' }), ['요청:done', '승인:done', '확정:current']);
  assert.deepEqual(states({ status: 'CANCELLED' }), ['요청:ended', '승인:ended', '확정:ended']);
});

function fake() {
  const make = tag => ({ tag, children: [], attrs: {}, className: '', textContent: '',
    append(...items) { this.children.push(...items); }, setAttribute(name, value) { this.attrs[name] = value; } });
  return { createElement: make };
}

test('the status cell renders a badge and an ordered progress list with text nodes only', () => {
  const doc = fake();
  const td = doc.createElement('td');
  fillStatusCell(doc, td, { status: 'APPROVED' });
  const [badge, steps] = td.children;
  assert.equal(badge.className, 'krds-badge bg-light-warning');
  assert.equal(badge.textContent, '승인');
  assert.equal(steps.tag, 'ol');
  assert.equal(steps.className, 'match-steps');
  assert.match(steps.attrs['aria-label'], /진행 단계/);
  assert.deepEqual(steps.children.map(li => li.className), ['match-step is-done', 'match-step is-current', 'match-step is-upcoming']);
  assert.equal(steps.children[1].attrs['aria-current'], 'step');
  assert.equal(steps.children[0].attrs['aria-current'], undefined);
  const ended = doc.createElement('td');
  fillStatusCell(doc, ended, { status: 'CANCELLED', cancelCause: 'CAREGIVER_DECLINED' });
  assert.match(ended.children[1].attrs['aria-label'], /종료/);
  assert.ok(ended.children[1].children.every(li => li.className === 'match-step is-ended'));
});
