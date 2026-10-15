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

test('month filter joins and splits year and month selects into the YYYY-MM query value',async()=>{
 const {calendarMonthValue,calendarMonthParts,calendarYearOptions}=await import('../src/main/frontend/calendar-slots.js');
 assert.equal(calendarMonthValue(2026,3),'2026-03');assert.equal(calendarMonthValue('2026','10'),'2026-10');assert.equal(calendarMonthValue('',''),'');
 assert.deepEqual(calendarMonthParts('2026-10'),{year:2026,month:10});assert.equal(calendarMonthParts('2026-13'),null);assert.equal(calendarMonthParts('bad'),null);
 assert.deepEqual(calendarYearOptions(2026),[2025,2026,2027]);assert.deepEqual(calendarYearOptions(2026,2030),[2025,2026,2027,2030]);assert.deepEqual(calendarYearOptions(2026,2020),[2020,2025,2026,2027]);
});

test('day summary lists only non-zero counts and stays complete for assistive text',async()=>{
 const {calendarDayChips,calendarDayAriaLabel}=await import('../src/main/frontend/calendar-slots.js');
 assert.deepEqual(calendarDayChips({available:2,blocked:1,archived:0}),[{key:'available',text:'가능 2'},{key:'blocked',text:'불가 1'}]);
 assert.deepEqual(calendarDayChips({available:0,blocked:0,archived:0}),[]);
 assert.equal(calendarDayAriaLabel('10월 15일 목요일',{available:2,blocked:1,archived:0}),'10월 15일 목요일, 가능 2건, 불가 1건');
 assert.equal(calendarDayAriaLabel('10월 16일 금요일',{available:0,blocked:0,archived:3}),'10월 16일 금요일, 보관 3건');
 assert.equal(calendarDayAriaLabel('10월 17일 토요일',{available:0,blocked:0,archived:0}),'10월 17일 토요일, 일정 없음');
});

test('calendar templates use year and month selects, explain native pickers and avoid zero-count clutter',async()=>{
 const {readFileSync}=await import('node:fs');const t=n=>readFileSync(new URL(`../src/main/webapp/WEB-INF/templates/${n}.html`,import.meta.url),'utf8');
 const view=t('calendar-fragments');assert.ok(!view.includes('type="month"'));assert.match(view,/id="slot-month-year"/);assert.match(view,/id="slot-month-month"/);
 for(const n of ['calendar-slots','admin-calendar-slots'])assert.match(t(n),/기기의 날짜·시간 선택기/);
 const js=readFileSync(new URL('../src/main/frontend/calendar-slots.js',import.meta.url),'utf8');assert.ok(!js.includes('가능 ${period.available}'));
});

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
