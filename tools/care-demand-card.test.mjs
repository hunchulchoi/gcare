import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';

// Card titles are computed in the viewer's time zone; run in Seoul so the expected text is fixed.
function card(record) {
  return JSON.parse(execFileSync(process.execPath, ['--input-type=module', '-e',
    `import { demandCard } from './src/main/frontend/care-demands.js'; console.log(JSON.stringify(demandCard(${JSON.stringify(record)})));`],
  { cwd: new URL('..', import.meta.url), env: { ...process.env, TZ: 'Asia/Seoul' }, encoding: 'utf8' }));
}
const seoul = (month, day, hour, minute = 0) => Date.UTC(2026, month - 1, day, hour - 9, minute);

test('a card title is the care type label and the date range, with the region as secondary text', () => {
  const result = card({ careType: 'AFTER_SCHOOL', regionCode: 'SEOUL-GN', careStartAt: seoul(10, 2, 9), careEndAt: seoul(10, 2, 12) });
  assert.equal(result.title, '방과후 돌봄 · 10월 2일 09:00–12:00');
  assert.equal(result.meta, '서울 강남구');
});

test('a range over several days names both days', () => {
  const result = card({ careType: 'INFANT', regionCode: 'SEOUL-SC', careStartAt: seoul(10, 2, 9), careEndAt: seoul(10, 3, 18, 30) });
  assert.equal(result.title, '영아 종일제 돌봄 · 10월 2일 09:00 – 10월 3일 18:30');
});

test('missing data is named instead of showing raw codes or empty text', () => {
  assert.equal(card({}).title, '돌봄 유형 미입력 · 일정 미입력');
  assert.equal(card({}).meta, '지역 미입력');
  assert.equal(card({ careType: 'AFTER_SCHOOL', careStartAt: seoul(10, 2, 9) }).title, '방과후 돌봄 · 10월 2일 09:00 시작');
  assert.doesNotMatch(JSON.stringify(card({ careType: 'AFTER_SCHOOL', regionCode: 'SEOUL-GN' })), /AFTER_SCHOOL|SEOUL-GN/);
});

test('the edit button keeps a meaningful accessible name', () => {
  const result = card({ careType: 'AFTER_SCHOOL', regionCode: 'SEOUL-GN', careStartAt: seoul(10, 2, 9), careEndAt: seoul(10, 2, 12) });
  assert.equal(result.name, '방과후 돌봄 10월 2일');
  assert.equal(card({ careType: 'AFTER_SCHOOL' }).name, '방과후 돌봄');
});
