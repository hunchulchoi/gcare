import test from 'node:test';
import assert from 'node:assert/strict';
import { codeLabel, codeOptions } from '../src/main/frontend/code-labels.js';

test('known codes read as Korean labels per group', () => {
  assert.equal(codeLabel('gender', 'FEMALE'), '여성');
  assert.equal(codeLabel('gender', 'M'), '남성');
  assert.equal(codeLabel('region', 'SEOUL-GN'), '서울 강남구');
  assert.equal(codeLabel('careType', 'INFANT'), '영아 종일제 돌봄');
  assert.equal(codeLabel('ageBand', 'INFANT'), '영아(만 0~2세)');
  assert.equal(codeLabel('notificationEvent', 'MATCH_AUTO_CANCELLED'), '매칭 자동 취소');
  assert.equal(codeLabel('audience', 'CAREGIVER'), '돌보미');
  assert.equal(codeLabel('channel', 'ALIMTALK'), '알림톡');
});

test('unknown or empty codes stay visible instead of disappearing', () => {
  assert.equal(codeLabel('region', 'BUSAN-HU'), 'BUSAN-HU');
  assert.equal(codeLabel('nope', 'X'), 'X');
  assert.equal(codeLabel('region', null), '-');
  assert.equal(codeLabel('region', ''), '-');
});

test('options list every code of a group for select and checkbox inputs', () => {
  const regions = codeOptions('region');
  assert.ok(regions.length >= 8);
  assert.deepEqual(regions[0], { value: 'SEOUL-GN', label: '서울 강남구' });
  assert.deepEqual(codeOptions('gender').map(o => o.value), ['FEMALE', 'MALE']);
  assert.deepEqual(codeOptions('nope'), []);
});

test('server-rendered code cells are relabelled from their data-code attribute', async () => {
  const { applyCodeLabels } = await import('../src/main/frontend/code-labels.js');
  const cells = [{ dataset: { codeGroup: 'region', code: 'SEOUL-MP' }, textContent: 'SEOUL-MP' },
    { dataset: { codeGroup: 'careType', code: '' }, textContent: '유형 미입력' }];
  applyCodeLabels({ querySelectorAll: selector => (selector === '[data-code-group]' ? cells : []) });
  assert.equal(cells[0].textContent, '서울 마포구');
  assert.equal(cells[1].textContent, '유형 미입력');
});
