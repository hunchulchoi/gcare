import test from 'node:test';
import assert from 'node:assert/strict';
import {calendarMonthRange,calendarCountsError,calendarInputError} from '../src/main/frontend/calendar-slots.js';
test('calendar month preserves local midnight and leap days',()=>{
 const m=calendarMonthRange('2024-02');assert.equal(m.days.length,29);assert.equal(new Date(m.fromAt).getDate(),1);assert.equal(new Date(m.toAt).getMonth(),2);
 for(const value of ['0000-01','2026-13','2026-1','bad'])assert.equal(calendarMonthRange(value),null);
});
test('period counts require matching window bounds and safe subset totals',()=>{
 const range=calendarMonthRange('2026-10'),data={total:5001,periods:range.days.map(day=>({fromAt:day.fromAt,toAt:day.toAt,available:5001,blocked:0,archived:0}))};
 assert.equal(calendarCountsError(data,range,5001),null);assert.ok(calendarCountsError({...data,total:5002},range,5001));
 assert.ok(calendarCountsError({...data,periods:[]},range,5001));
 data.periods[0].available=5002;assert.ok(calendarCountsError(data,range,5001));
});
test('editor rejects invalid intervals, reason on availability and unknown types',()=>{
 const valid={kind:'BLOCKED',startAt:1000,endAt:2000,reason:'합성 <literal>\n사유'};assert.equal(calendarInputError(valid),null);
 for(const update of [{endAt:1000},{startAt:NaN},{kind:'CONFIRMED'},{kind:'AVAILABLE'},{reason:'\ud800'},{reason:' '},{reason:'x'.repeat(4001)}])assert.ok(calendarInputError({...valid,...update}));
 assert.equal(calendarInputError({...valid,kind:'AVAILABLE',reason:null}),null);
});

test('desktop calendar aligns dates with Sunday-first weekday columns',()=>assert.equal(calendarMonthRange('2026-10').weekOffset,4));

test('administrator schedule summary is literal metadata and does not expose reason fields',async()=>{
 const {adminCalendarSnapshotText}=await import('../src/main/frontend/calendar-slots.js');
 const text=adminCalendarSnapshotText({slotId:'test',memberId:'<literal>',kind:'BLOCKED',startAt:1000,endAt:2000,status:'STORED',revision:0,source:'CAREGIVER',reason:'private reason'});
 assert.match(text,/<literal>/);assert.match(text,/불가/);assert.ok(!text.includes('private reason'));
});

test('calendar source distinguishes administrator correction from caregiver changes',async()=>{
 const {calendarSourceLabel,adminCalendarSnapshotText}=await import('../src/main/frontend/calendar-slots.js');
 assert.equal(calendarSourceLabel('ADMIN'),'관리자');assert.equal(calendarSourceLabel('CAREGIVER'),'돌보미');assert.match(calendarSourceLabel('UNKNOWN'),/확인/);
 assert.match(adminCalendarSnapshotText({slotId:'test',memberId:'test',kind:'BLOCKED',startAt:1000,endAt:2000,status:'STORED',revision:1,source:'ADMIN'}),/최근 변경 주체: 관리자/);
});

test('administrator correction requires valid times and a separate canonical change reason',async()=>{
 const {adminCalendarCorrectionError}=await import('../src/main/frontend/calendar-slots.js');
 const valid={startAt:1000,endAt:2000,changeReason:'합성 정정 <literal>\n사유'};
 assert.equal(adminCalendarCorrectionError(valid),null);
 for(const update of [{endAt:1000},{changeReason:''},{changeReason:' trailing'},{changeReason:'\ud800'},{changeReason:'control\u0001'},{changeReason:'x'.repeat(4001)}])assert.ok(adminCalendarCorrectionError({...valid,...update}));
});
