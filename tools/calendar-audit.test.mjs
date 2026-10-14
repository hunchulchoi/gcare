import test from 'node:test';
import assert from 'node:assert/strict';
const slot='11111111-1111-4111-8111-111111111111';
const valid=()=>({auditId:'22222222-2222-4222-8222-222222222222',entityId:slot,entityType:'BLOCKED_SLOT',adminMemberId:'<literal>',action:'UPDATED',beforeRevision:0,afterRevision:1,beforeStartAt:1000,beforeEndAt:2000,beforeStatus:'STORED',afterStartAt:1100,afterEndAt:2000,afterStatus:'STORED',afterSnapshotId:'33333333-3333-4333-8333-333333333333',occurredAt:3000,changeReason:'합성 <literal> 정정'});
test('audit rows require the bound slot and coherent immutable before/after metadata',async()=>{
 const {calendarAuditError}=await import('../src/main/frontend/calendar-audit.js');
 assert.equal(calendarAuditError(valid(),slot),null);
 for(const change of [{entityId:'other'},{auditId:'bad'},{afterRevision:0},{beforeStatus:'ARCHIVED'},{action:'UNKNOWN'},{afterEndAt:1100},{adminMemberId:' trailing'}])assert.ok(calendarAuditError({...valid(),...change},slot));
 assert.ok(calendarAuditError({...valid(),changeReason:''},slot,true));
});
test('audit text includes literal correction details without caregiver private fields',async()=>{
 const {calendarAuditText}=await import('../src/main/frontend/calendar-audit.js');
 const text=calendarAuditText({...valid(),reason:'private caregiver reason'});
 assert.match(text,/\.100 UTC[+-]/);assert.match(text,/<literal>/);assert.match(text,/합성 <literal> 정정/);assert.ok(!text.includes('private caregiver reason'));
});
test('audit registration ignores unrelated pages',async()=>{
 const {registerCalendarAudit}=await import('../src/main/frontend/calendar-audit.js');
 assert.equal(typeof registerCalendarAudit({querySelector:()=>null},{}),'function');
});
