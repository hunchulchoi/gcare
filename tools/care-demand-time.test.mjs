import test from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';

function inZone(zone, expression) {
  return JSON.parse(execFileSync(process.execPath, ['--input-type=module', '-e',
    `import { parseDemandTime, formatDemandTime } from './src/main/frontend/care-demands.js'; console.log(JSON.stringify(${expression}));`],
  { cwd: new URL('..', import.meta.url), env: { ...process.env, TZ: zone }, encoding: 'utf8' }));
}

test('Seoul input keeps seconds and milliseconds through display and resubmit', () => {
  assert.deepEqual(inZone('Asia/Seoul', `(() => {
    const value = '2026-10-13T09:00:12.345';
    const timestamp = parseDemandTime(value);
    return [timestamp, formatDemandTime(timestamp), parseDemandTime(formatDemandTime(timestamp))];
  })()`), [Date.UTC(2026, 9, 13, 0, 0, 12, 345), '2026-10-13T09:00:12.345', Date.UTC(2026, 9, 13, 0, 0, 12, 345)]);
});

test('nonexistent DST time is rejected rather than silently moved forward', () => {
  assert.equal(inZone('America/New_York', 'Number.isNaN(parseDemandTime("2026-03-08T02:30"))'), true);
});

test('formatting after DST transition does not move a valid instant', () => {
  assert.deepEqual(inZone('America/New_York', '[formatDemandTime(Date.UTC(2026,2,8,7,30)), parseDemandTime("2026-03-08T03:30")]'),
    ['2026-03-08T03:30:00.000', Date.UTC(2026, 2, 8, 7, 30)]);
});

test('invalid calendar dates and unsupported forms are rejected', () => {
  assert.equal(inZone('UTC', `['2026-02-30T09:00','2026-13-01T09:00','0000-01-01T09:00',
    '2026-10-13','2026-10-13T09:00Z','2026-10-13T24:00'].every(value => Number.isNaN(parseDemandTime(value)))`), true);
});

test('empty input stays absent and early years are not mapped to 1900', () => {
  assert.deepEqual(inZone('UTC', '[parseDemandTime(""), formatDemandTime(null), formatDemandTime(parseDemandTime("0099-01-01T09:00"))]'),
    [null, '', '0099-01-01T09:00:00.000']);
});

test('unchanged DST overlap retains the existing later instant; new input uses the earlier instant', () => {
  assert.deepEqual(inZone('America/New_York', `[
    parseDemandTime('2026-11-01T01:30', Date.UTC(2026,10,1,6,30)),
    parseDemandTime('2026-11-01T01:30'),
    parseDemandTime('2026-11-01T02:30', Date.UTC(2026,10,1,6,30))]`),
  [Date.UTC(2026, 10, 1, 6, 30), Date.UTC(2026, 10, 1, 5, 30), Date.UTC(2026, 10, 1, 7, 30)]);
});
